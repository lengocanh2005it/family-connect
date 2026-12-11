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

type MomentBody = { id: string; caption: string | null; commentCount: number };

describe("Moment sync: GET /v1/families/:id/moments/changes (W3-B6)", () => {
  let api: TestApp;
  let alice: TestUser;
  let bob: TestUser;
  let familyId: string;
  let aliceToken: string;
  let bobToken: string;
  let path: string;

  beforeAll(async () => {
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
    path = `/families/${familyId}/moments/changes`;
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

  /** Alice posts a moment with this caption and returns its id. */
  async function post(caption: string): Promise<string> {
    const response = await call(
      aliceToken,
      "POST",
      `/families/${familyId}/moments`,
      { requestId: crypto.randomUUID(), caption }
    );
    expect(response.status).toBe(201);
    return ((await response.json()) as { id: string }).id;
  }

  const remove = async (id: string) =>
    expect((await call(aliceToken, "DELETE", `/moments/${id}`)).status).toBe(
      204
    );

  it("sends a snapshot of live moments, oldest change first, exactly as the feed sends them", async () => {
    await post("first");
    const gone = await post("deleted before the first sync");
    await post("second");
    await remove(gone);

    const page = await sync<MomentBody>(api, bobToken, path);

    const feed = (await (
      await call(bobToken, "GET", `/families/${familyId}/moments`)
    ).json()) as { items: unknown[] };
    expect(page.changes).toEqual([...feed.items].reverse());
    expect(page.changes.map((m) => m.caption)).toEqual(["first", "second"]);
    expect(page).toMatchObject({ tombstones: [], hasMore: false });
  });

  it("sends an edit as a change and a deletion as a tombstone without content", async () => {
    const kept = await post("kept");
    const edited = await post("before the edit");
    const removed = await post("secret caption");
    const start = await sync<MomentBody>(api, bobToken, path);

    const patched = await call(aliceToken, "PATCH", `/moments/${edited}`, {
      caption: "after the edit",
    });
    expect(patched.status).toBe(200);
    await remove(removed);
    const page = await sync<MomentBody>(api, bobToken, path, {
      since: start.nextCursor,
    });

    expect(page.changes).toEqual([
      expect.objectContaining({ id: edited, caption: "after the edit" }),
    ]);
    expect(page.tombstones).toEqual([
      { id: removed, deletedAt: expect.any(String) },
    ]);
    expect(JSON.stringify(page)).not.toContain("secret caption");
    expect(JSON.stringify(page)).not.toContain(kept);

    const again = await sync<MomentBody>(api, bobToken, path, {
      since: page.nextCursor,
    });
    expect(again).toMatchObject({ changes: [], tombstones: [] });
  });

  it("sends a moment again when its comment count changes", async () => {
    const moment = await post("with comments");
    const start = await sync<MomentBody>(api, bobToken, path);

    const commented = await call(
      bobToken,
      "POST",
      `/moments/${moment}/comments`,
      { body: "nice" }
    );
    expect(commented.status).toBe(201);
    const { id: commentId } = (await commented.json()) as { id: string };
    const added = await sync<MomentBody>(api, bobToken, path, {
      since: start.nextCursor,
    });
    expect(added.changes).toEqual([
      expect.objectContaining({ id: moment, commentCount: 1 }),
    ]);

    const deleted = await call(bobToken, "DELETE", `/comments/${commentId}`);
    expect(deleted.status).toBe(204);
    const dropped = await sync<MomentBody>(api, bobToken, path, {
      since: added.nextCursor,
    });
    expect(dropped.changes).toEqual([
      expect.objectContaining({ id: moment, commentCount: 0 }),
    ]);

    // A write that leaves deleted_at as it was is not a change of the moment.
    await api.prisma.momentComment.updateMany({
      where: { moment_id: moment },
      data: {
        deleted_at: (
          await api.prisma.momentComment.findFirstOrThrow({
            where: { moment_id: moment },
          })
        ).deleted_at,
      },
    });
    const untouched = await sync<MomentBody>(api, bobToken, path, {
      since: dropped.nextCursor,
    });
    expect(untouched).toMatchObject({ changes: [], tombstones: [] });
  });

  it("pages through every change exactly once, also rows stamped in the same millisecond", async () => {
    const ids = await Promise.all(
      ["a", "b", "c", "d", "e"].map((c) => post(c))
    );
    const start = await sync<MomentBody>(api, bobToken, path);
    // One statement touches every row, so they share one millisecond stamp.
    await api.prisma.moment.updateMany({
      where: { family_id: familyId },
      data: { caption: "edited" },
    });

    const seen: string[] = [];
    let since = start.nextCursor;
    for (let attempt = 0; attempt < 10; attempt++) {
      const page = await sync<MomentBody>(api, bobToken, path, {
        since,
        limit: 1,
      });
      seen.push(...page.changes.map((m) => m.id));
      since = page.nextCursor;
      if (!page.hasMore) break;
    }

    expect(seen.sort()).toEqual([...ids].sort());
  });

  it("rejects a malformed cursor and one from another family's stream", async () => {
    const other = await createUser(api.prisma);
    const otherFamily = await createFamily(api.prisma, { owner: other });
    const { nextCursor } = await sync<MomentBody>(
      api,
      await loginAs(api.url, other),
      `/families/${otherFamily.id}/moments/changes`
    );

    for (const since of ["garbage", nextCursor]) {
      const response = await getChanges(api, bobToken, path, { since });
      expect(response.status).toBe(400);
      expect(await response.json()).toMatchObject({
        code: "SYNC_CURSOR_INVALID",
      });
    }
  });

  it("hides the family from a user of another family, before reading the cursor", async () => {
    await post("private");
    const mallory = await createUser(api.prisma);
    await createFamily(api.prisma, { owner: mallory });
    const malloryToken = await loginAs(api.url, mallory);

    await expectOutsider404(await getChanges(api, malloryToken, path));
    await expectOutsider404(
      await getChanges(api, malloryToken, path, { since: "garbage" })
    );
  });

  it("returns 404 to a member who left, even with a valid cursor", async () => {
    await post("before leaving");
    const { nextCursor } = await sync<MomentBody>(api, bobToken, path);
    const left = await call(bobToken, "POST", `/families/${familyId}/leave`, {
      requestId: crypto.randomUUID(),
    });
    expect(left.status).toBe(204);
    await post("after leaving");

    await expectOutsider404(await getChanges(api, bobToken, path));
    await expectOutsider404(
      await getChanges(api, bobToken, path, { since: nextCursor })
    );
  });

  it("hides moments deleted before the caller joined or rejoined, also from a rewound cursor", async () => {
    const live = await post("still here");
    await remove(await post("deleted before Dave joined"));
    await tick();
    const dave = await createUser(api.prisma, { displayName: "Dave" });
    await api.prisma.familyMember.create({
      data: { family_id: familyId, user_id: dave.id, role: "MEMBER" },
    });
    const daveToken = await loginAs(api.url, dave);
    const since = rewoundCursor(`moments:${familyId}`);

    const joined = await sync<MomentBody>(api, daveToken, path, { since });
    expect(joined.changes.map((m) => m.id)).toEqual([live]);
    expect(joined.tombstones).toEqual([]);

    // Bob leaves, a moment is deleted while he is out, and he rejoins.
    const left = await call(bobToken, "POST", `/families/${familyId}/leave`, {
      requestId: crypto.randomUUID(),
    });
    expect(left.status).toBe(204);
    await remove(live);
    await tick();
    const invite = await call(
      aliceToken,
      "POST",
      `/families/${familyId}/invites`,
      {}
    );
    const { token } = (await invite.json()) as { token: string };
    const claimed = await call(bobToken, "POST", "/invites/claim", { token });
    expect(claimed.status).toBe(201);
    const rejoined = await sync<MomentBody>(api, bobToken, path, { since });
    expect(rejoined).toMatchObject({ changes: [], tombstones: [] });

    const later = await post("deleted after they joined");
    await remove(later);
    // Dave was a member for both deletions, Bob only for the last one.
    const dave2 = await sync<MomentBody>(api, daveToken, path, { since });
    expect(dave2.tombstones.map((t) => t.id).sort()).toEqual(
      [live, later].sort()
    );
    const bob2 = await sync<MomentBody>(api, bobToken, path, { since });
    expect(bob2.tombstones.map((t) => t.id)).toEqual([later]);
  });
});
