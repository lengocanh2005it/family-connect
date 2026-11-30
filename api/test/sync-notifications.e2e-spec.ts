import { createApiDocument } from "../src/configure-swagger.js";
import { NotificationPort } from "../src/modules/notifications/application/notification.port.js";
import { clientHeaders, type TestApp } from "./support/index.js";
import { startSyncTestApp, syncClient } from "./support/sync.js";

type NotificationBody = { id: string; count: number; readAt: string | null };

describe("Notification sync (W3-B6, F21)", () => {
  let api: TestApp;
  let client: ReturnType<typeof syncClient>;
  let port: NotificationPort;
  const CHANGES = "/notifications/changes";

  beforeAll(async () => {
    api = await startSyncTestApp();
    client = syncClient(api);
    port = api.app.get(NotificationPort);
  });

  afterAll(async () => {
    await api?.close();
  });

  const groupMessage = (familyId: string, actorId: string, chat: string) =>
    port.notify({
      type: "GROUP_MESSAGES",
      familyId,
      actorId,
      entityId: chat,
    });

  it("sends collapse bumps, reads and deletions after the snapshot", async () => {
    const { sync, call } = client;
    const { alice, carol, home, bobToken } = await client.family();
    const chat = crypto.randomUUID();
    await port.notify({
      type: "MEMBER_JOINED",
      familyId: home.id,
      actorId: carol.id,
      entityId: carol.id,
    });
    await groupMessage(home.id, alice.id, chat);

    const snapshot = await sync(bobToken, CHANGES);
    const [joined, group] = snapshot.changes as NotificationBody[];
    expect(snapshot.changes).toHaveLength(2);
    expect(snapshot.tombstones).toEqual([]);

    await groupMessage(home.id, alice.id, chat);
    const bumped = await sync(bobToken, CHANGES, snapshot.nextCursor);
    expect(bumped.changes).toEqual([
      expect.objectContaining({ id: group!.id, count: 2 }),
    ]);

    expect(
      (await call(bobToken, `/notifications/${joined!.id}/read`, "POST")).status
    ).toBe(204);
    const read = await sync(bobToken, CHANGES, bumped.nextCursor);
    expect(read.changes).toEqual([
      expect.objectContaining({ id: joined!.id, readAt: expect.any(String) }),
    ]);

    await port.entityDeleted(chat);
    const deleted = await sync(bobToken, CHANGES, read.nextCursor);
    expect(deleted.changes).toEqual([]);
    expect(deleted.tombstones).toEqual([
      { id: group!.id, deletedAt: expect.any(String) },
    ]);
    // The inbox and a fresh snapshot no longer show the deleted row.
    const inbox = (await (await call(bobToken, "/notifications")).json()) as {
      items: NotificationBody[];
    };
    expect(inbox.items.map((n) => n.id)).toEqual([joined!.id]);
    expect((await sync(bobToken, CHANGES)).changes.map((n) => n.id)).toEqual([
      joined!.id,
    ]);
  });

  it("tombstones the rows of a family the user left and restores them on rejoin", async () => {
    const { sync, deactivate } = client;
    const { alice, bob, home, bobToken } = await client.family();
    await groupMessage(home.id, alice.id, crypto.randomUUID());
    const snapshot = await sync(bobToken, CHANGES);
    const [row] = snapshot.changes as NotificationBody[];

    await deactivate(home.id, bob);
    const left = await sync(bobToken, CHANGES, snapshot.nextCursor);
    expect(left.changes).toEqual([]);
    expect(left.tombstones).toEqual([
      { id: row!.id, deletedAt: expect.any(String) },
    ]);
    expect((await sync(bobToken, CHANGES)).changes).toEqual([]);

    await api.prisma.familyMember.update({
      where: { family_id_user_id: { family_id: home.id, user_id: bob.id } },
      data: { status: "ACTIVE" },
    });
    const back = await sync(bobToken, CHANGES, left.nextCursor);
    expect(back.changes.map((n) => n.id)).toEqual([row!.id]);
  });

  it("keeps each user on their own stream", async () => {
    const { sync, call } = client;
    const { alice, home, aliceToken, bobToken, carolToken } =
      await client.family();
    await groupMessage(home.id, alice.id, crypto.randomUUID());

    // Alice is the actor: Bob and Carol have a row, Alice does not.
    expect((await sync(aliceToken, CHANGES)).changes).toEqual([]);
    const bobs = await sync(bobToken, CHANGES);
    const carols = await sync(carolToken, CHANGES);
    expect(bobs.changes[0]?.id).not.toEqual(carols.changes[0]?.id);

    const stolen = await call(
      carolToken,
      `${CHANGES}?since=${encodeURIComponent(bobs.nextCursor)}`
    );
    expect(stolen.status).toBe(400);
    expect(await stolen.json()).toMatchObject({
      code: "SYNC_CURSOR_INVALID",
    });
  });

  it("requires a token and documents the route", async () => {
    const response = await fetch(`${api.url}/v1${CHANGES}`, {
      headers: clientHeaders,
    });
    expect(response.status).toBe(401);
    const operation = createApiDocument(api.app).paths[
      "/v1/notifications/changes"
    ]?.get;
    expect(operation?.security).toEqual([{ bearer: [] }]);
    expect(Object.keys(operation?.responses ?? {})).toEqual(
      expect.arrayContaining(["200", "400", "401"])
    );
  });
});
