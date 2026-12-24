import {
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

type MemberBody = { userId: string; displayName: string; role: string };

describe("Member sync: GET /v1/families/:id/members/changes (W3-B6)", () => {
  let api: TestApp;
  let alice: TestUser;
  let bob: TestUser;
  let carol: TestUser;
  let familyId: string;
  let aliceToken: string;
  let path: string;

  beforeAll(async () => {
    api = await startSyncTestApp();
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
    aliceToken = await loginAs(api.url, alice);
    path = `/families/${familyId}/members/changes`;
  });

  const deactivate = (user: TestUser) =>
    api.prisma.familyMember.update({
      where: { family_id_user_id: { family_id: familyId, user_id: user.id } },
      data: { status: "INACTIVE" },
    });

  it("sends a snapshot of active members without tombstones", async () => {
    await deactivate(carol);

    const page = await sync<MemberBody>(api, aliceToken, path);

    expect(page.changes).toHaveLength(2);
    expect(page.changes).toEqual(
      expect.arrayContaining([
        {
          userId: alice.id,
          displayName: "Alice",
          avatarVersion: null,
          role: "OWNER",
        },
        {
          userId: bob.id,
          displayName: "Bob",
          avatarVersion: null,
          role: "MEMBER",
        },
      ])
    );
    expect(page).toMatchObject({ tombstones: [], hasMore: false });
  });

  it("sends a removed member as a tombstone without the name, and a rename as a change", async () => {
    const start = await sync<MemberBody>(api, aliceToken, path);

    await deactivate(carol);
    await api.prisma.profile.update({
      where: { id: bob.id },
      data: { display_name: "Robert" },
    });
    const page = await sync<MemberBody>(api, aliceToken, path, {
      since: start.nextCursor,
    });

    expect(page.changes).toEqual([
      {
        userId: bob.id,
        displayName: "Robert",
        avatarVersion: null,
        role: "MEMBER",
      },
    ]);
    expect(page.tombstones).toEqual([
      { id: carol.id, deletedAt: expect.any(String) },
    ]);
    expect(JSON.stringify(page)).not.toContain("Carol");

    const again = await sync<MemberBody>(api, aliceToken, path, {
      since: page.nextCursor,
    });
    expect(again).toMatchObject({ changes: [], tombstones: [] });
  });

  it("sends a member again for a new picture and for a removed one", async () => {
    let since = (await sync<MemberBody>(api, aliceToken, path)).nextCursor;
    for (const avatarPath of ["bob.jpg", null]) {
      await api.prisma.profile.update({
        where: { id: bob.id },
        data: { avatar_path: avatarPath },
      });
      const page = await sync<MemberBody>(api, aliceToken, path, { since });
      expect(page.changes).toEqual([
        {
          userId: bob.id,
          displayName: "Bob",
          avatarVersion: avatarPath && expect.stringMatching(/^[0-9a-f]{16}$/),
          role: "MEMBER",
        },
      ]);
      since = page.nextCursor;
    }
  });

  it("does not resend a member for a change the member DTO does not show", async () => {
    const start = await sync<MemberBody>(api, aliceToken, path);

    await api.prisma.familyMember.update({
      where: { family_id_user_id: { family_id: familyId, user_id: bob.id } },
      data: { status_text: "At school", status_emoji: "🏫" },
    });
    const page = await sync<MemberBody>(api, aliceToken, path, {
      since: start.nextCursor,
    });

    expect(page).toMatchObject({ changes: [], tombstones: [] });
  });

  it("does not tell a former family about a removed member's rename", async () => {
    const snapshot = await sync<MemberBody>(api, aliceToken, path);
    await deactivate(carol);
    const start = await sync<MemberBody>(api, aliceToken, path, {
      since: snapshot.nextCursor,
    });
    expect(start.tombstones).toEqual([
      { id: carol.id, deletedAt: expect.any(String) },
    ]);

    await api.prisma.profile.update({
      where: { id: carol.id },
      data: { display_name: "Caroline" },
    });
    const page = await sync<MemberBody>(api, aliceToken, path, {
      since: start.nextCursor,
    });

    expect(page).toMatchObject({ changes: [], tombstones: [] });
  });

  it("sends a member who rejoins as a change again", async () => {
    await deactivate(carol);
    const snapshot = await sync<MemberBody>(api, aliceToken, path);

    await api.prisma.familyMember.update({
      where: { family_id_user_id: { family_id: familyId, user_id: carol.id } },
      data: { status: "ACTIVE" },
    });
    const page = await sync<MemberBody>(api, aliceToken, path, {
      since: snapshot.nextCursor,
    });

    expect(page.changes).toEqual([
      {
        userId: carol.id,
        displayName: "Carol",
        avatarVersion: null,
        role: "MEMBER",
      },
    ]);
  });

  it("pages through every member exactly once", async () => {
    const seen: string[] = [];
    let since: string | undefined;
    for (let call = 0; call < 10; call++) {
      const page = await sync<MemberBody>(api, aliceToken, path, {
        since,
        limit: 1,
      });
      seen.push(...page.changes.map((m) => m.userId));
      since = page.nextCursor;
      if (!page.hasMore) break;
    }

    expect(seen.sort()).toEqual([alice.id, bob.id, carol.id].sort());
  });

  it("rejects a malformed cursor with 400 SYNC_CURSOR_INVALID", async () => {
    const response = await getChanges(api, aliceToken, path, {
      since: "garbage",
    });

    expect(response.status).toBe(400);
    expect(await response.json()).toMatchObject({
      code: "SYNC_CURSOR_INVALID",
    });
  });

  it("rejects an oversized cursor with 400", async () => {
    const response = await getChanges(api, aliceToken, path, {
      since: "a".repeat(1_000),
    });

    expect(response.status).toBe(400);
    expect(await response.json()).toMatchObject({ code: "VALIDATION_FAILED" });
  });

  it("hides the family from a user of another family, before reading the cursor", async () => {
    const mallory = await createUser(api.prisma);
    await createFamily(api.prisma, { owner: mallory });
    const malloryToken = await loginAs(api.url, mallory);

    await expectOutsider404(await getChanges(api, malloryToken, path));
    await expectOutsider404(
      await getChanges(api, malloryToken, path, { since: "garbage" })
    );
  });

  it("returns 404 to a member removed while offline, even with a valid cursor", async () => {
    const bobToken = await loginAs(api.url, bob);
    const { nextCursor } = await sync<MemberBody>(api, bobToken, path);
    await deactivate(bob);

    await expectOutsider404(
      await getChanges(api, bobToken, path, { since: nextCursor })
    );
  });

  it("hides members who left before the caller joined, also from a rewound cursor", async () => {
    await deactivate(carol);
    await tick();
    const dave = await createUser(api.prisma, { displayName: "Dave" });
    await api.prisma.familyMember.create({
      data: { family_id: familyId, user_id: dave.id, role: "MEMBER" },
    });
    const daveToken = await loginAs(api.url, dave);
    const since = rewoundCursor(`members:${familyId}`);

    const joined = await sync<MemberBody>(api, daveToken, path, { since });
    expect(joined.changes.map((m) => m.userId).sort()).toEqual(
      [alice.id, bob.id, dave.id].sort()
    );
    expect(joined.tombstones).toEqual([]);

    await deactivate(bob);
    const later = await sync<MemberBody>(api, daveToken, path, { since });
    expect(later.tombstones.map((t) => t.id)).toEqual([bob.id]);
  });
});
