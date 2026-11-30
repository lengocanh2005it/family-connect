import { expectOutsider404, type TestApp } from "./support/index.js";
import { startSyncTestApp, syncClient } from "./support/sync.js";

describe("Member sync (W3-B6, F21)", () => {
  let api: TestApp;
  let client: ReturnType<typeof syncClient>;

  beforeAll(async () => {
    api = await startSyncTestApp();
    client = syncClient(api);
  });

  afterAll(async () => {
    await api?.close();
  });

  const changes = (familyId: string) => `/families/${familyId}/members/changes`;

  it("sends a snapshot, then only renames and removals as tombstones", async () => {
    const { call, sync, family, deactivate } = client;
    const { alice, bob, carol, home, aliceToken, carolToken } = await family();

    const snapshot = await sync(aliceToken, changes(home.id));
    expect(snapshot.changes.map((m) => m.userId).sort()).toEqual(
      [alice.id, bob.id, carol.id].sort()
    );
    expect(snapshot).toMatchObject({ tombstones: [], hasMore: false });

    await deactivate(home.id, bob);
    const rename = await call(carolToken, "/me", "PATCH", {
      displayName: "Caz",
    });
    expect(rename.status).toBe(200);

    const delta = await sync(aliceToken, changes(home.id), snapshot.nextCursor);
    expect(delta.changes).toEqual([
      { userId: carol.id, displayName: "Caz", role: "MEMBER" },
    ]);
    expect(delta.tombstones).toEqual([
      { id: bob.id, deletedAt: expect.any(String) },
    ]);

    const empty = await sync(aliceToken, changes(home.id), delta.nextCursor);
    expect(empty).toMatchObject({ changes: [], tombstones: [] });
  });

  it("pages one member at a time through rows written at the same instant", async () => {
    const { sync, family } = client;
    const { alice, bob, carol, home, aliceToken } = await family();
    // The insert trigger stamps each row with its own clock_timestamp(), so
    // tie them with one UPDATE to a shared time later than every row (a value
    // that differs from each row's own, so the trigger keeps it).
    await api.prisma.$executeRaw`
      UPDATE family_members
      SET updated_at = (
        SELECT max(updated_at) + interval '1 millisecond'
        FROM family_members WHERE family_id = ${home.id}::uuid
      )
      WHERE family_id = ${home.id}::uuid`;
    const stamps = await api.prisma.familyMember.findMany({
      where: { family_id: home.id },
      select: { updated_at: true },
    });
    expect(new Set(stamps.map((m) => m.updated_at.getTime())).size).toBe(1);

    const seen: string[] = [];
    let since: string | undefined;
    let hasMore = true;
    while (hasMore) {
      const page = await sync(aliceToken, changes(home.id), since, 1);
      seen.push(...page.changes.map((m) => m.userId!));
      ({ nextCursor: since, hasMore } = page);
    }

    expect(seen).toEqual([alice.id, bob.id, carol.id].sort());
  });

  it("returns 404 to an outsider and to a removed member", async () => {
    const { call, sync, family, deactivate } = client;
    const { bob, home, aliceToken, bobToken, malloryToken } = await family();
    const { nextCursor } = await sync(aliceToken, changes(home.id));

    await expectOutsider404(await call(malloryToken, changes(home.id)));
    await expectOutsider404(
      await call(malloryToken, `${changes(home.id)}?since=${nextCursor}`)
    );
    await sync(bobToken, changes(home.id));
    await deactivate(home.id, bob);
    await expectOutsider404(await call(bobToken, changes(home.id)));
  });

  it("rejects a cursor from another family or an edited one", async () => {
    const { call, sync, family } = client;
    const { home, aliceToken } = await family();
    const other = await family();
    const foreign = await sync(other.aliceToken, changes(other.home.id));
    const [payload, mac] = (
      await sync(aliceToken, changes(home.id))
    ).nextCursor.split(".");

    for (const since of [foreign.nextCursor, `${payload}x.${mac}`]) {
      const response = await call(
        aliceToken,
        `${changes(home.id)}?since=${since}`
      );
      expect(response.status).toBe(400);
      expect(await response.json()).toMatchObject({
        code: "SYNC_CURSOR_INVALID",
      });
    }
  });
});
