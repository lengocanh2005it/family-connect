import { NotificationPort } from "../src/modules/notifications/application/notification.port.js";
import {
  clientHeaders,
  createFamily,
  createUser,
  loginAs,
  type TestApp,
  type TestUser,
} from "./support/index.js";
import { getChanges, startSyncTestApp, sync } from "./support/sync.js";

type Row = { id: string; type: string; count: number; readAt: string | null };

const PATH = "/notifications/changes";

describe("Notification sync: GET /v1/notifications/changes (W3-B6)", () => {
  let api: TestApp;
  let port: NotificationPort;
  let alice: TestUser;
  let bob: TestUser;
  let carol: TestUser;
  let familyId: string;
  let conversationId: string;
  let aliceToken: string;
  let bobToken: string;

  beforeAll(async () => {
    api = await startSyncTestApp({ RATE_LIMIT_LOGIN_IP: "1000/60" });
    port = api.app.get(NotificationPort);
  });

  afterAll(async () => {
    await api?.close();
  });

  beforeEach(async () => {
    alice = await createUser(api.prisma, { displayName: "Alice" });
    bob = await createUser(api.prisma, { displayName: "Bob" });
    carol = await createUser(api.prisma, { displayName: "Carol" });
    familyId = (
      await createFamily(api.prisma, { owner: alice, members: [bob, carol] })
    ).id;
    [aliceToken, bobToken] = await Promise.all([
      loginAs(api.url, alice),
      loginAs(api.url, bob),
    ]);
    const group = await call(
      aliceToken,
      "GET",
      `/families/${familyId}/conversations/group`
    );
    conversationId = ((await group.json()) as { id: string }).id;
  });

  const call = (token: string, method: string, route: string, body?: unknown) =>
    fetch(`${api.url}/v1${route}`, {
      method,
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${token}`,
        ...(body !== undefined && { "Content-Type": "application/json" }),
      },
      body: body === undefined ? undefined : JSON.stringify(body),
    });

  /** Carol writes in the family chat: one collapsed row for Alice and for Bob. */
  const groupMessage = () =>
    port.notify({
      type: "GROUP_MESSAGES",
      familyId,
      actorId: carol.id,
      entityId: conversationId,
    });

  /** Carol joined: one row for Alice and for Bob. */
  const memberJoined = () =>
    port.notify({
      type: "MEMBER_JOINED",
      familyId,
      actorId: carol.id,
      entityId: carol.id,
    });

  /** Alice posts a moment, Bob comments, and Alice and Carol are notified. */
  async function commentOnAliceMoment() {
    const moment = await call(
      aliceToken,
      "POST",
      `/families/${familyId}/moments`,
      { requestId: crypto.randomUUID(), caption: "synthetic" }
    );
    const { id: momentId } = (await moment.json()) as { id: string };
    const comment = await call(
      bobToken,
      "POST",
      `/moments/${momentId}/comments`,
      { body: "nice" }
    );
    const { id: commentId } = (await comment.json()) as { id: string };
    await port.notify({
      type: "COMMENT_ADDED",
      familyId,
      actorId: bob.id,
      entityId: commentId,
      parentId: momentId,
    });
    return { momentId, commentId };
  }

  const inbox = async (token: string) =>
    (
      (await (await call(token, "GET", "/notifications")).json()) as {
        items: Row[];
      }
    ).items;

  it("sends a snapshot of the caller's inbox rows exactly as the inbox sends them", async () => {
    await groupMessage();
    await memberJoined();

    const page = await sync<Row>(api, aliceToken, PATH);

    const rows = await inbox(aliceToken);
    expect(rows).toHaveLength(2);
    expect(page.changes).toHaveLength(2);
    expect(page.changes).toEqual(expect.arrayContaining(rows));
    expect(page).toMatchObject({ tombstones: [], hasMore: false });
  });

  it("sends a new row, a collapsed count and a read as changes since the cursor", async () => {
    await memberJoined();
    const start = await sync<Row>(api, aliceToken, PATH);

    await groupMessage();
    await groupMessage();
    const grown = await sync<Row>(api, aliceToken, PATH, {
      since: start.nextCursor,
    });
    expect(grown.changes).toEqual([
      expect.objectContaining({ type: "GROUP_MESSAGES", count: 2 }),
    ]);

    await call(
      aliceToken,
      "POST",
      `/notifications/${grown.changes[0]!.id}/read`
    );
    const read = await sync<Row>(api, aliceToken, PATH, {
      since: grown.nextCursor,
    });
    expect(read.changes).toEqual([
      expect.objectContaining({
        id: grown.changes[0]!.id,
        readAt: expect.any(String),
      }),
    ]);
    expect(read.tombstones).toEqual([]);
  });

  it.each(["comment", "moment"] as const)(
    "sends a tombstone when the %s behind a notification is deleted",
    async (target) => {
      const { momentId, commentId } = await commentOnAliceMoment();
      const start = await sync<Row>(api, aliceToken, PATH);
      const [row] = start.changes;
      expect(row).toMatchObject({ type: "COMMENT_ADDED" });

      const deleted =
        target === "comment"
          ? await call(bobToken, "DELETE", `/comments/${commentId}`)
          : await call(aliceToken, "DELETE", `/moments/${momentId}`);
      expect(deleted.status).toBe(204);

      const page = await sync<Row>(api, aliceToken, PATH, {
        since: start.nextCursor,
      });
      expect(page.changes).toEqual([]);
      expect(page.tombstones).toEqual([
        { id: row!.id, deletedAt: expect.any(String) },
      ]);
      expect(await sync<Row>(api, aliceToken, PATH)).toMatchObject({
        changes: [],
        tombstones: [],
      });
    }
  );

  it("sends a tombstone when the owner module reports the entity deleted, but not to a member who left", async () => {
    const checkin = crypto.randomUUID();
    await port.notify({
      type: "CHECKIN_CREATED",
      familyId,
      actorId: carol.id,
      entityId: checkin,
    });
    const start = await sync<Row>(api, aliceToken, PATH);
    const bobStart = await sync<Row>(api, bobToken, PATH);
    const left = await call(bobToken, "POST", `/families/${familyId}/leave`, {
      requestId: crypto.randomUUID(),
    });
    expect(left.status).toBe(204);
    const bobGone = await sync<Row>(api, bobToken, PATH, {
      since: bobStart.nextCursor,
    });
    expect(bobGone.tombstones).toHaveLength(1);

    await port.entityDeleted(checkin);

    const page = await sync<Row>(api, aliceToken, PATH, {
      since: start.nextCursor,
    });
    expect(page.changes).toEqual([]);
    expect(page.tombstones.map((t) => t.id)).toEqual([start.changes[0]!.id]);
    expect(await inbox(aliceToken)).toEqual([]);
    // Bob already has his tombstone and hears nothing about the deletion.
    expect(
      await sync<Row>(api, bobToken, PATH, { since: bobGone.nextCursor })
    ).toMatchObject({ changes: [], tombstones: [] });
  });

  /** Alice sends Bob a direct message through the API, which notifies Bob. */
  async function directMessage() {
    const dm = await call(
      aliceToken,
      "POST",
      `/families/${familyId}/conversations/direct`,
      { userId: bob.id }
    );
    const { id: dmId } = (await dm.json()) as { id: string };
    const sent = await call(
      aliceToken,
      "POST",
      `/conversations/${dmId}/messages`,
      {
        clientMessageId: crypto.randomUUID(),
        body: "synthetic",
      }
    );
    expect(sent.status).toBe(201);
    return ((await sent.json()) as { id: string }).id;
  }

  it("sends a tombstone when the direct message behind a notification is deleted", async () => {
    const messageId = await directMessage();
    const start = await sync<Row>(api, bobToken, PATH);
    expect(start.changes).toEqual([
      expect.objectContaining({ type: "DM_RECEIVED" }),
    ]);

    await api.prisma.message.update({
      where: { id: messageId },
      data: { deleted_at: new Date() },
    });

    const page = await sync<Row>(api, bobToken, PATH, {
      since: start.nextCursor,
    });
    expect(page.changes).toEqual([]);
    expect(page.tombstones.map((t) => t.id)).toEqual([start.changes[0]!.id]);
  });

  it("keeps the notification of an archived DM a tombstone after a rejoin", async () => {
    await directMessage();
    await memberJoined();
    const start = await sync<Row>(api, bobToken, PATH);
    const dmRow = start.changes.find((row) => row.type === "DM_RECEIVED")!;
    const joinRow = start.changes.find((row) => row.type === "MEMBER_JOINED")!;

    const removed = await call(
      aliceToken,
      "DELETE",
      `/families/${familyId}/members/${bob.id}`,
      { requestId: crypto.randomUUID() }
    );
    expect(removed.status).toBe(204);
    const invite = await call(
      aliceToken,
      "POST",
      `/families/${familyId}/invites`,
      {}
    );
    const { token } = (await invite.json()) as { token: string };
    expect(
      (await call(bobToken, "POST", "/invites/claim", { token })).status
    ).toBe(201);

    const back = await sync<Row>(api, bobToken, PATH, {
      since: start.nextCursor,
    });
    expect(back.changes.map((row) => row.id)).toContain(joinRow.id);
    expect(back.changes.map((row) => row.id)).not.toContain(dmRow.id);
    expect(back.tombstones.map((t) => t.id)).toEqual([dmRow.id]);
  });

  it("sends a member who left only tombstones for that family, and the rows again after a rejoin", async () => {
    await groupMessage();
    await memberJoined();
    const start = await sync<Row>(api, bobToken, PATH);
    expect(start.changes).toHaveLength(2);

    const left = await call(bobToken, "POST", `/families/${familyId}/leave`, {
      requestId: crypto.randomUUID(),
    });
    expect(left.status).toBe(204);
    // Sent after Bob left: he is no longer a recipient.
    await groupMessage();

    const page = await sync<Row>(api, bobToken, PATH, {
      since: start.nextCursor,
    });
    expect(page.changes).toEqual([]);
    expect(page.tombstones.map((t) => t.id).sort()).toEqual(
      start.changes.map((row) => row.id).sort()
    );
    expect(await sync<Row>(api, bobToken, PATH)).toMatchObject({
      changes: [],
      tombstones: [],
    });

    const invite = await call(
      aliceToken,
      "POST",
      `/families/${familyId}/invites`,
      {}
    );
    const { token } = (await invite.json()) as { token: string };
    expect(
      (await call(bobToken, "POST", "/invites/claim", { token })).status
    ).toBe(201);
    const back = await sync<Row>(api, bobToken, PATH, {
      since: page.nextCursor,
    });
    expect(back.changes.map((row) => row.id).sort()).toEqual(
      start.changes.map((row) => row.id).sort()
    );
  });

  it("does not tell a member who left about later deletions in that family", async () => {
    const { commentId } = await commentOnAliceMoment();
    const carolToken = await loginAs(api.url, carol);
    const start = await sync<Row>(api, carolToken, PATH);
    expect(start.changes).toHaveLength(1);
    const left = await call(carolToken, "POST", `/families/${familyId}/leave`, {
      requestId: crypto.randomUUID(),
    });
    expect(left.status).toBe(204);
    const gone = await sync<Row>(api, carolToken, PATH, {
      since: start.nextCursor,
    });
    expect(gone.tombstones).toHaveLength(1);

    const deleted = await call(bobToken, "DELETE", `/comments/${commentId}`);
    expect(deleted.status).toBe(204);

    expect(
      await sync<Row>(api, carolToken, PATH, { since: gone.nextCursor })
    ).toMatchObject({ changes: [], tombstones: [] });
  });

  it("pages through every change exactly once, also rows stamped in the same millisecond", async () => {
    const start = await sync<Row>(api, aliceToken, PATH);
    for (let i = 0; i < 5; i++) {
      await port.notify({
        type: "CHECKIN_CREATED",
        familyId,
        actorId: carol.id,
        entityId: crypto.randomUUID(),
        recipientIds: [alice.id],
      });
    }
    // One statement touches every row, so they share one millisecond stamp.
    await api.prisma.notification.updateMany({
      where: { recipient_id: alice.id },
      data: { count: 1 },
    });

    const seen: string[] = [];
    let since = start.nextCursor;
    for (let attempt = 0; attempt < 10; attempt++) {
      const page = await sync<Row>(api, aliceToken, PATH, { since, limit: 1 });
      seen.push(...page.changes.map((row) => row.id));
      since = page.nextCursor;
      if (!page.hasMore) break;
    }

    expect(seen).toHaveLength(5);
    expect(new Set(seen).size).toBe(5);
  });

  it("never sends another user's rows, and rejects another user's cursor", async () => {
    const mallory = await createUser(api.prisma);
    await createFamily(api.prisma, { owner: mallory });
    const malloryToken = await loginAs(api.url, mallory);
    const malloryStart = await sync<Row>(api, malloryToken, PATH);
    await groupMessage();
    const aliceSync = await sync<Row>(api, aliceToken, PATH);
    expect(aliceSync.changes).toHaveLength(1);

    expect(await sync<Row>(api, malloryToken, PATH)).toMatchObject({
      changes: [],
      tombstones: [],
    });
    // Carol caused the event: nothing for her either.
    const carolToken = await loginAs(api.url, carol);
    expect((await sync<Row>(api, carolToken, PATH)).changes).toEqual([]);

    for (const since of ["garbage", aliceSync.nextCursor]) {
      const response = await getChanges(api, malloryToken, PATH, { since });
      expect(response.status).toBe(400);
      expect(await response.json()).toMatchObject({
        code: "SYNC_CURSOR_INVALID",
      });
    }
    // With her own cursor she reads only her own stream: not even an id.
    expect(
      await sync<Row>(api, malloryToken, PATH, {
        since: malloryStart.nextCursor,
      })
    ).toMatchObject({ changes: [], tombstones: [] });
  });

  it("requires a token", async () => {
    const response = await fetch(`${api.url}/v1${PATH}`, {
      headers: clientHeaders,
    });
    expect(response.status).toBe(401);
  });
});
