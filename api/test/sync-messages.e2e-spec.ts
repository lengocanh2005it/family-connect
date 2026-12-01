import { expectOutsider404, type TestApp } from "./support/index.js";
import { startSyncTestApp, syncClient } from "./support/sync.js";

describe("Message sync (W3-B6, F21)", () => {
  let api: TestApp;
  let client: ReturnType<typeof syncClient>;

  beforeAll(async () => {
    api = await startSyncTestApp();
    client = syncClient(api);
  });

  afterAll(async () => {
    await api?.close();
  });

  const changes = (conversationId: string) =>
    `/conversations/${conversationId}/messages/changes`;

  /** The family of `syncClient().family()` with its group conversation. */
  async function chatRoom() {
    const room = await client.family();
    const response = await client.call(
      room.aliceToken,
      `/families/${room.home.id}/conversations/group`
    );
    const group = (await response.json()) as { id: string };
    return { ...room, group };
  }

  const send = (token: string, conversationId: string, body: string) =>
    client
      .call(token, `/conversations/${conversationId}/messages`, "POST", {
        clientMessageId: crypto.randomUUID(),
        body,
      })
      .then(async (r) => (await r.json()) as { id: string });

  it("pages through a snapshot, then sends new messages and deletions", async () => {
    const { sync } = client;
    const { group, aliceToken, bobToken } = await chatRoom();
    const sent = [];
    for (const body of ["one", "two", "three"]) {
      sent.push(await send(aliceToken, group.id, body));
    }

    const first = await sync(bobToken, changes(group.id), undefined, 2);
    const second = await sync(bobToken, changes(group.id), first.nextCursor, 2);
    expect(first.hasMore).toBe(true);
    expect(second.hasMore).toBe(false);
    expect([...first.changes, ...second.changes].map((m) => m.body)).toEqual([
      "one",
      "two",
      "three",
    ]);

    await api.prisma.message.update({
      where: { id: sent[0]!.id },
      data: { deleted_at: new Date() },
    });
    const four = await send(aliceToken, group.id, "four");

    const delta = await sync(bobToken, changes(group.id), second.nextCursor);
    expect(delta.changes.map((m) => m.id)).toEqual([four.id]);
    // A tombstone carries no body.
    expect(delta.tombstones).toEqual([
      { id: sent[0]!.id, deletedAt: expect.any(String) },
    ]);
  });

  it("breaks ties on equal timestamps by id, sending each message once", async () => {
    const { sync } = client;
    const { group, aliceToken } = await chatRoom();
    const { nextCursor } = await sync(aliceToken, changes(group.id));
    const ids = [];
    for (const body of ["a", "b", "c"]) {
      ids.push((await send(aliceToken, group.id, body)).id);
    }
    // Stamp all three with one time just after the newest (database clock).
    // It must differ from each row's own value, or the trigger restamps it.
    const newest = await api.prisma.message.findUniqueOrThrow({
      where: { id: ids[2] },
    });
    await api.prisma.message.updateMany({
      where: { id: { in: ids } },
      data: { updated_at: new Date(newest.updated_at.getTime() + 1) },
    });
    await new Promise((resolve) => setTimeout(resolve, 20));

    const seen: string[] = [];
    let since = nextCursor;
    for (let page = 0; page < 3; page++) {
      const result = await sync(aliceToken, changes(group.id), since, 1);
      seen.push(...result.changes.map((m) => m.id!));
      since = result.nextCursor;
    }

    expect(seen).toEqual([...ids].sort());
    expect((await sync(aliceToken, changes(group.id), since)).changes).toEqual(
      []
    );
  });

  type InboxRow = { type: string; count: number; readAt: string | null };
  const unread = async (token: string) => {
    const response = await client.call(token, "/notifications");
    const { items } = (await response.json()) as { items: InboxRow[] };
    return items.filter((row) => row.readAt === null);
  };

  it("marks the chat read for a member who catches up through changes", async () => {
    const { sync, call } = client;
    const { alice, home, group, aliceToken, bobToken, carolToken } =
      await chatRoom();
    const dm = (await (
      await call(
        bobToken,
        `/families/${home.id}/conversations/direct`,
        "POST",
        {
          userId: alice.id,
        }
      )
    ).json()) as { id: string };
    // Bob has both chats open: he holds a cursor for each.
    const groupCursor = (await sync(bobToken, changes(group.id))).nextCursor;
    const dmCursor = (await sync(bobToken, changes(dm.id))).nextCursor;

    await send(aliceToken, group.id, "dinner?");
    await send(aliceToken, group.id, "at 7");
    await send(aliceToken, dm.id, "psst");
    // The hints make his open chats catch up.
    const caughtUp = await sync(bobToken, changes(group.id), groupCursor);
    await sync(bobToken, changes(dm.id), dmCursor);

    expect(caughtUp.changes.map((m) => m.body)).toEqual(["dinner?", "at 7"]);
    expect(await unread(bobToken)).toEqual([]);
    // Carol only reads her inbox: the group row stays collapsed and unread.
    expect(await unread(carolToken)).toEqual([
      expect.objectContaining({ type: "GROUP_MESSAGES", count: 2 }),
    ]);
  });

  it("returns 404 to an outsider and to a removed member", async () => {
    const { call, sync, deactivate } = client;
    const { bob, home, group, bobToken, malloryToken } = await chatRoom();
    const { nextCursor } = await sync(bobToken, changes(group.id));

    await expectOutsider404(await call(malloryToken, changes(group.id)));
    await deactivate(home.id, bob);
    await expectOutsider404(
      await call(bobToken, `${changes(group.id)}?since=${nextCursor}`)
    );
  });

  it("hides a DM from a member of the same family who is not in it", async () => {
    const { call, sync } = client;
    const { bob, home, aliceToken, carolToken } = await client.family();
    const opened = await call(
      aliceToken,
      `/families/${home.id}/conversations/direct`,
      "POST",
      { userId: bob.id }
    );
    const dm = (await opened.json()) as { id: string };
    await send(aliceToken, dm.id, "Synthetic DM text");
    const { nextCursor, changes: sent } = await sync(
      aliceToken,
      changes(dm.id)
    );
    expect(sent).toHaveLength(1);

    await expectOutsider404(await call(carolToken, changes(dm.id)));
    await expectOutsider404(
      await call(carolToken, `${changes(dm.id)}?since=${nextCursor}`)
    );
  });
});
