import {
  clientHeaders,
  createFamily,
  createUser,
  expectOutsider404,
  loginAs,
  type TestApp,
  type TestUser,
} from "./support/index.js";
import { startSyncTestApp, sync } from "./support/sync.js";

type Counts = Record<"LIKE" | "LOVE" | "HAHA" | "WOW" | "SAD", number>;
type ReactionState = { reactionCounts: Counts; myReaction: string | null };
type MomentBody = { id: string } & ReactionState;

const ZERO: Counts = { LIKE: 0, LOVE: 0, HAHA: 0, WOW: 0, SAD: 0 };

describe("Moment reactions: PUT/DELETE /v1/moments/:id/reaction (W3-H6)", () => {
  let api: TestApp;
  let alice: TestUser;
  let bob: TestUser;
  let mallory: TestUser;
  let familyId: string;
  let aliceToken: string;
  let bobToken: string;
  let malloryToken: string;
  let momentId: string;

  beforeAll(async () => {
    // The sync variant has no settle window, so a reaction shows up in the
    // next sync call at once.
    api = await startSyncTestApp({ RATE_LIMIT_LOGIN_IP: "1000/60" });
  });

  afterAll(async () => {
    await api?.close();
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

  const react = (token: string, type: unknown, id = momentId) =>
    call(token, "PUT", `/moments/${id}/reaction`, { type });

  const unreact = (token: string, id = momentId) =>
    call(token, "DELETE", `/moments/${id}/reaction`);

  async function state(response: Response): Promise<ReactionState> {
    expect(response.status).toBe(200);
    return (await response.json()) as ReactionState;
  }

  async function feed(token: string): Promise<MomentBody> {
    const response = await call(token, "GET", `/families/${familyId}/moments`);
    expect(response.status).toBe(200);
    const { items } = (await response.json()) as { items: MomentBody[] };
    const moment = items.find((m) => m.id === momentId);
    expect(moment).toBeDefined();
    return moment!;
  }

  const storedRows = () =>
    api.prisma.momentReaction.findMany({
      where: { moment_id: momentId },
      orderBy: { user_id: "asc" },
      select: { user_id: true, type: true },
    });

  beforeEach(async () => {
    alice = await createUser(api.prisma, { displayName: "Alice" });
    bob = await createUser(api.prisma, { displayName: "Bob" });
    mallory = await createUser(api.prisma, { displayName: "Mallory" });
    familyId = (
      await createFamily(api.prisma, { owner: alice, members: [bob] })
    ).id;
    await createFamily(api.prisma, { owner: mallory });
    [aliceToken, bobToken, malloryToken] = await Promise.all([
      loginAs(api.url, alice),
      loginAs(api.url, bob),
      loginAs(api.url, mallory),
    ]);
    const posted = await call(
      aliceToken,
      "POST",
      `/families/${familyId}/moments`,
      {
        requestId: crypto.randomUUID(),
        caption: "Dinner",
      }
    );
    expect(posted.status).toBe(201);
    momentId = ((await posted.json()) as { id: string }).id;
  });

  it("starts with every count at 0 and no reaction of the caller", async () => {
    const moment = await feed(bobToken);
    expect(moment.reactionCounts).toEqual(ZERO);
    expect(moment.myReaction).toBeNull();
  });

  it("adds, changes and removes the caller's one reaction", async () => {
    expect(await state(await react(bobToken, "LIKE"))).toEqual({
      reactionCounts: { ...ZERO, LIKE: 1 },
      myReaction: "LIKE",
    });

    expect(await state(await react(bobToken, "LOVE"))).toEqual({
      reactionCounts: { ...ZERO, LOVE: 1 },
      myReaction: "LOVE",
    });
    expect(await storedRows()).toEqual([{ user_id: bob.id, type: "LOVE" }]);

    expect(await state(await unreact(bobToken))).toEqual({
      reactionCounts: ZERO,
      myReaction: null,
    });
    expect(await storedRows()).toEqual([]);
  });

  it("treats the same type again and a delete without a reaction as no change", async () => {
    await state(await react(bobToken, "WOW"));
    expect(await state(await react(bobToken, "WOW"))).toEqual({
      reactionCounts: { ...ZERO, WOW: 1 },
      myReaction: "WOW",
    });

    await state(await unreact(bobToken));
    expect(await state(await unreact(bobToken))).toEqual({
      reactionCounts: ZERO,
      myReaction: null,
    });
  });

  it("keeps one row per member when the same member sends PUTs at once", async () => {
    const responses = await Promise.all(
      ["LIKE", "LOVE", "HAHA", "WOW", "SAD", "LIKE"].map((type) =>
        react(bobToken, type)
      )
    );
    expect(responses.map((r) => r.status)).toEqual([
      200, 200, 200, 200, 200, 200,
    ]);
    expect(await storedRows()).toHaveLength(1);
    const moment = await feed(bobToken);
    expect(Object.values(moment.reactionCounts).reduce((a, b) => a + b)).toBe(
      1
    );
  });

  it("counts every member and shows each one their own reaction in the feed", async () => {
    await state(await react(aliceToken, "LOVE"));
    await state(await react(bobToken, "LOVE"));
    await state(await react(bobToken, "SAD"));

    const asAlice = await feed(aliceToken);
    const asBob = await feed(bobToken);
    expect(asAlice.reactionCounts).toEqual({ ...ZERO, LOVE: 1, SAD: 1 });
    expect(asBob.reactionCounts).toEqual(asAlice.reactionCounts);
    expect(asAlice.myReaction).toBe("LOVE");
    expect(asBob.myReaction).toBe("SAD");
  });

  it("returns 404 to a member of another family and changes nothing", async () => {
    await state(await react(bobToken, "LIKE"));

    await expectOutsider404(await react(malloryToken, "SAD"));
    await expectOutsider404(await unreact(malloryToken));

    expect(await storedRows()).toEqual([{ user_id: bob.id, type: "LIKE" }]);
  });

  it("returns 404 to a member who left the family", async () => {
    await state(await react(bobToken, "LIKE"));
    await api.prisma.familyMember.update({
      where: { family_id_user_id: { family_id: familyId, user_id: bob.id } },
      data: { status: "INACTIVE" },
    });

    await expectOutsider404(await react(bobToken, "LOVE"));
    await expectOutsider404(await unreact(bobToken));
    expect(await storedRows()).toEqual([{ user_id: bob.id, type: "LIKE" }]);
  });

  it("returns 404 for a deleted moment and for a moment that does not exist", async () => {
    expect(
      (await call(aliceToken, "DELETE", `/moments/${momentId}`)).status
    ).toBe(204);
    await expectOutsider404(await react(bobToken, "LIKE"));
    await expectOutsider404(await unreact(bobToken));

    const missing = crypto.randomUUID();
    await expectOutsider404(await react(bobToken, "LIKE", missing));
    await expectOutsider404(await unreact(bobToken, missing));
  });

  it.each([
    ["an unknown type", { type: "ANGRY" }],
    ["a lowercase type", { type: "like" }],
    ["no type", {}],
  ])("rejects %s with 400", async (_label, body) => {
    const response = await call(
      bobToken,
      "PUT",
      `/moments/${momentId}/reaction`,
      body
    );
    expect(response.status).toBe(400);
    expect(((await response.json()) as { code: string }).code).toBe(
      "VALIDATION_FAILED"
    );
    expect(await storedRows()).toEqual([]);
  });

  it("rejects a malformed moment id with 400", async () => {
    expect((await react(bobToken, "LIKE", "not-a-uuid")).status).toBe(400);
  });

  it("requires a token", async () => {
    const response = await fetch(`${api.url}/v1/moments/${momentId}/reaction`, {
      method: "PUT",
      headers: { ...clientHeaders, "Content-Type": "application/json" },
      body: JSON.stringify({ type: "LIKE" }),
    });
    expect(response.status).toBe(401);
  });

  it("sends the moment again on the sync stream when a reaction is added, changed or removed", async () => {
    const path = `/families/${familyId}/moments/changes`;
    let cursor = (await sync<MomentBody>(api, aliceToken, path)).nextCursor;

    const expectResent = async (counts: Counts, mine: string | null) => {
      const page = await sync<MomentBody>(api, aliceToken, path, {
        since: cursor,
      });
      expect(page.changes).toEqual([
        expect.objectContaining({
          id: momentId,
          reactionCounts: counts,
          myReaction: mine,
        }),
      ]);
      cursor = page.nextCursor;
    };

    await state(await react(bobToken, "HAHA"));
    await expectResent({ ...ZERO, HAHA: 1 }, null);

    await state(await react(bobToken, "WOW"));
    await expectResent({ ...ZERO, WOW: 1 }, null);

    await state(await react(aliceToken, "LIKE"));
    await expectResent({ ...ZERO, WOW: 1, LIKE: 1 }, "LIKE");

    await state(await unreact(bobToken));
    await expectResent({ ...ZERO, LIKE: 1 }, "LIKE");
  });
});
