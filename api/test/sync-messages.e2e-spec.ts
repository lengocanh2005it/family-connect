import {
  clientHeaders,
  createFamily,
  createUser,
  expectOutsider404,
  loginAs,
  type TestApp,
  type TestUser,
} from "./support/index.js";
import {
  getChanges,
  rewoundCursor,
  startSyncTestApp,
  sync,
  tick,
} from "./support/sync.js";

type MessageBody = { id: string; body: string | null };

describe("Message sync: GET /v1/conversations/:id/messages/changes (W3-B6)", () => {
  let api: TestApp;
  let alice: TestUser;
  let bob: TestUser;
  let familyId: string;
  let aliceToken: string;
  let bobToken: string;
  let conversationId: string;
  let path: string;

  beforeAll(async () => {
    // Every case logs in two to four users; keep the login limit out of the way.
    api = await startSyncTestApp({ RATE_LIMIT_LOGIN_IP: "1000/60" });
  });

  afterAll(async () => {
    await api?.close();
  });

  beforeEach(async () => {
    alice = await createUser(api.prisma, { displayName: "Alice" });
    bob = await createUser(api.prisma, { displayName: "Bob" });
    familyId = (
      await createFamily(api.prisma, { owner: alice, members: [bob] })
    ).id;
    [aliceToken, bobToken] = await Promise.all([
      loginAs(api.url, alice),
      loginAs(api.url, bob),
    ]);
    const group = await call(
      aliceToken,
      `/families/${familyId}/conversations/group`
    );
    conversationId = ((await group.json()) as { id: string }).id;
    path = `/conversations/${conversationId}/messages/changes`;
  });

  const call = (
    token: string,
    route: string,
    body?: unknown,
    method?: string
  ) =>
    fetch(`${api.url}/v1${route}`, {
      method: method ?? (body === undefined ? "GET" : "POST"),
      headers: {
        ...clientHeaders,
        Authorization: `Bearer ${token}`,
        ...(body !== undefined && { "Content-Type": "application/json" }),
      },
      body: body === undefined ? undefined : JSON.stringify(body),
    });

  /** Alice sends `content` to a conversation (the group by default). */
  async function send(
    content: string | Record<string, unknown>,
    to = conversationId
  ): Promise<string> {
    const response = await call(aliceToken, `/conversations/${to}/messages`, {
      clientMessageId: crypto.randomUUID(),
      ...(typeof content === "string" ? { body: content } : content),
    });
    expect(response.status).toBe(201);
    return ((await response.json()) as { id: string }).id;
  }

  /** Opens the Alice and Bob DM and returns its id. */
  async function openDm(token = aliceToken, peer = bob): Promise<string> {
    const response = await call(
      token,
      `/families/${familyId}/conversations/direct`,
      { userId: peer.id }
    );
    expect(response.status).toBe(200);
    return ((await response.json()) as { id: string }).id;
  }

  const softDelete = (id: string) =>
    api.prisma.message.update({
      where: { id },
      data: { deleted_at: new Date() },
    });

  it("sends a snapshot of live messages, oldest first, without tombstones", async () => {
    const first = await send("first");
    const gone = await send("deleted before the first sync");
    const second = await send("second");
    await softDelete(gone);

    const page = await sync<MessageBody>(api, bobToken, path);

    expect(page.changes.map((m) => m.body)).toEqual(["first", "second"]);
    expect(page.changes.map((m) => m.id)).toEqual([first, second]);
    expect(page).toMatchObject({ tombstones: [], hasMore: false });
  });

  it("sends only what changed since the cursor, and a deletion as a tombstone without its body", async () => {
    const kept = await send("kept");
    const removed = await send("secret text");
    const start = await sync<MessageBody>(api, bobToken, path);

    await softDelete(removed);
    const added = await send("new while offline");
    const page = await sync<MessageBody>(api, bobToken, path, {
      since: start.nextCursor,
    });

    expect(page.changes).toEqual([
      expect.objectContaining({ id: added, body: "new while offline" }),
    ]);
    expect(page.tombstones).toEqual([
      { id: removed, deletedAt: expect.any(String) },
    ]);
    expect(JSON.stringify(page)).not.toContain("secret text");
    expect(JSON.stringify(page)).not.toContain(kept);

    const again = await sync<MessageBody>(api, bobToken, path, {
      since: page.nextCursor,
    });
    expect(again).toMatchObject({ changes: [], tombstones: [] });
  });

  it("pages through every change exactly once, also rows stamped in the same millisecond", async () => {
    const ids = await Promise.all(
      ["a", "b", "c", "d", "e"].map((body) => send(body))
    );
    const start = await sync<MessageBody>(api, bobToken, path);
    // One statement touches every row, so most share one millisecond stamp.
    await api.prisma.message.updateMany({
      where: { conversation_id: conversationId },
      data: { body: "edited" },
    });

    const seen: string[] = [];
    let since = start.nextCursor;
    for (let attempt = 0; attempt < 10; attempt++) {
      const page = await sync<MessageBody>(api, bobToken, path, {
        since,
        limit: 1,
      });
      seen.push(...page.changes.map((m) => m.id));
      since = page.nextCursor;
      if (!page.hasMore) break;
    }

    expect(seen.sort()).toEqual([...ids].sort());
  });

  it.each(["garbage", "", "eyJ2IjoxfQ"])(
    "rejects the cursor %p with 400 SYNC_CURSOR_INVALID",
    async (since) => {
      const response = await getChanges(api, bobToken, path, { since });

      expect(response.status).toBe(400);
      expect(await response.json()).toMatchObject({
        code: "SYNC_CURSOR_INVALID",
      });
    }
  );

  it("rejects a cursor from another conversation's stream", async () => {
    await send("hello");
    const other = await createUser(api.prisma);
    const otherFamily = await createFamily(api.prisma, { owner: other });
    const otherToken = await loginAs(api.url, other);
    const otherGroup = await call(
      otherToken,
      `/families/${otherFamily.id}/conversations/group`
    );
    const otherId = ((await otherGroup.json()) as { id: string }).id;
    const { nextCursor } = await sync<MessageBody>(
      api,
      otherToken,
      `/conversations/${otherId}/messages/changes`
    );

    const response = await getChanges(api, bobToken, path, {
      since: nextCursor,
    });

    expect(response.status).toBe(400);
    expect(await response.json()).toMatchObject({
      code: "SYNC_CURSOR_INVALID",
    });
  });

  it("hides the conversation from a user of another family, before reading the cursor", async () => {
    const mallory = await createUser(api.prisma);
    await createFamily(api.prisma, { owner: mallory });
    const malloryToken = await loginAs(api.url, mallory);

    await expectOutsider404(await getChanges(api, malloryToken, path));
    await expectOutsider404(
      await getChanges(api, malloryToken, path, { since: "garbage" })
    );
  });

  it("returns 404 to a member removed while offline, even with a valid cursor", async () => {
    await send("before removal");
    const { nextCursor } = await sync<MessageBody>(api, bobToken, path);
    await api.prisma.familyMember.update({
      where: { family_id_user_id: { family_id: familyId, user_id: bob.id } },
      data: { status: "INACTIVE" },
    });
    await send("after removal");

    await expectOutsider404(
      await getChanges(api, bobToken, path, { since: nextCursor })
    );
  });

  it("sends a LOCATION message with its snapshot, exactly as history does", async () => {
    await send({
      type: "LOCATION",
      location: {
        lat: 10.7769,
        lon: 106.7009,
        accuracy: 12.5,
        capturedAt: "2026-12-01T02:00:00.000Z",
      },
    });
    await send("text after the pin");

    const page = await sync<MessageBody>(api, bobToken, path);

    const history = (await (
      await call(bobToken, `/conversations/${conversationId}/messages`)
    ).json()) as { items: unknown[] };
    expect(page.changes).toEqual([...history.items].reverse());
    expect(page.changes[0]).toMatchObject({
      type: "LOCATION",
      body: null,
      location: { lat: 10.7769, lon: 106.7009 },
    });
  });

  it("syncs a DM for its two members and hides it from a third family member", async () => {
    const carol = await createUser(api.prisma, { displayName: "Carol" });
    await api.prisma.familyMember.create({
      data: { family_id: familyId, user_id: carol.id, role: "MEMBER" },
    });
    const carolToken = await loginAs(api.url, carol);
    const dm = await openDm();
    const dmPath = `/conversations/${dm}/messages/changes`;
    const sent = await send("just for Bob", dm);

    for (const token of [aliceToken, bobToken]) {
      const page = await sync<MessageBody>(api, token, dmPath);
      expect(page.changes).toEqual([
        expect.objectContaining({ id: sent, body: "just for Bob" }),
      ]);
    }
    await expectOutsider404(await getChanges(api, carolToken, dmPath));
  });

  /** The Owner removes Bob through the API (which archives his DMs), then Bob rejoins. */
  async function removeAndRejoinBob(): Promise<void> {
    const removed = await call(
      aliceToken,
      `/families/${familyId}/members/${bob.id}`,
      { requestId: crypto.randomUUID() },
      "DELETE"
    );
    expect(removed.status).toBe(204);
    const invite = await call(aliceToken, `/families/${familyId}/invites`, {});
    const { token } = (await invite.json()) as { token: string };
    const claimed = await call(bobToken, "/invites/claim", { token });
    expect(claimed.status).toBe(201);
  }

  it("keeps an archived DM closed to the member who left, also after a rejoin", async () => {
    const dm = await openDm();
    const dmPath = `/conversations/${dm}/messages/changes`;
    const sent = await send("before you left", dm);
    const { nextCursor } = await sync<MessageBody>(api, bobToken, dmPath);

    await removeAndRejoinBob();

    await expectOutsider404(await getChanges(api, bobToken, dmPath));
    await expectOutsider404(
      await getChanges(api, bobToken, dmPath, { since: nextCursor })
    );
    // The member who stayed still syncs the archived history.
    const kept = await sync<MessageBody>(api, aliceToken, dmPath);
    expect(kept.changes.map((m) => m.id)).toEqual([sent]);
    // The new DM is a new stream that starts empty.
    const fresh = await openDm(bobToken, alice);
    expect(fresh).not.toBe(dm);
    expect(
      await sync<MessageBody>(
        api,
        bobToken,
        `/conversations/${fresh}/messages/changes`
      )
    ).toMatchObject({ changes: [], tombstones: [] });
  });

  it("hides messages deleted before the caller joined, also from a rewound cursor", async () => {
    const live = await send("still here");
    await softDelete(await send("deleted before Dave joined"));
    await tick();
    const dave = await createUser(api.prisma, { displayName: "Dave" });
    await api.prisma.familyMember.create({
      data: { family_id: familyId, user_id: dave.id, role: "MEMBER" },
    });
    const daveToken = await loginAs(api.url, dave);
    const since = rewoundCursor(`messages:${conversationId}`);

    const joined = await sync<MessageBody>(api, daveToken, path, { since });
    expect(joined.changes.map((m) => m.id)).toEqual([live]);
    expect(joined.tombstones).toEqual([]);

    await softDelete(live);
    const later = await sync<MessageBody>(api, daveToken, path, { since });
    expect(later.tombstones.map((t) => t.id)).toEqual([live]);
  });
});
