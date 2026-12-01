import { MomentsFixture, notFound } from "./moments-fixture.js";

// W3-H6 (F14): reactions on a moment with PostgreSQL.
type Summary = {
  counts: Record<string, number>;
  myReaction: string | null;
};
type Moment = { id: string; reactions: Summary };
const ZERO = { LIKE: 0, LOVE: 0, HAHA: 0, WOW: 0, SAD: 0 };

describe("Moments: reactions (W3-H6) with PostgreSQL", () => {
  const f = new MomentsFixture();

  beforeAll(() => f.start());
  afterAll(() => f.stop());
  beforeEach(() => f.seed());
  afterEach(() => f.clean());

  const reaction = (momentId: string) => `/moments/${momentId}/reaction`;
  const react = (momentId: string, as: string, type: string) =>
    f.call("PUT", reaction(momentId), as, { type });

  it("adds, changes and removes one reaction per member, with counts in the feed and detail", async () => {
    const { familyId, aliceId, bobId } = f.ids;
    const moment = await f.post(aliceId, familyId);

    expect((await react(moment.id, aliceId, "LOVE")).status).toBe(200);
    const added = await react(moment.id, bobId, "LOVE");
    expect(await added.json()).toEqual({
      counts: { ...ZERO, LOVE: 2 },
      myReaction: "LOVE",
    });

    const changed = await react(moment.id, bobId, "HAHA");
    expect(await changed.json()).toEqual({
      counts: { ...ZERO, LOVE: 1, HAHA: 1 },
      myReaction: "HAHA",
    });
    expect(
      await f.prisma.momentReaction.count({ where: { moment_id: moment.id } })
    ).toBe(2);

    const feed = (await (
      await f.call("GET", `/families/${familyId}/moments`, aliceId)
    ).json()) as { items: Moment[] };
    expect(feed.items[0]?.reactions).toEqual({
      counts: { ...ZERO, LOVE: 1, HAHA: 1 },
      myReaction: "LOVE",
    });

    const removed = await f.call("DELETE", reaction(moment.id), bobId);
    expect(removed.status).toBe(200);
    expect(await removed.json()).toEqual({
      counts: { ...ZERO, LOVE: 1 },
      myReaction: null,
    });
    const detail = (await (
      await f.call("GET", `/moments/${moment.id}`, bobId)
    ).json()) as Moment;
    expect(detail.reactions).toEqual({
      counts: { ...ZERO, LOVE: 1 },
      myReaction: null,
    });
  });

  it("keeps one row for concurrent and repeated calls", async () => {
    const { familyId, aliceId, bobId } = f.ids;
    const moment = await f.post(aliceId, familyId);

    const responses = await Promise.all([
      react(moment.id, bobId, "WOW"),
      react(moment.id, bobId, "SAD"),
      react(moment.id, bobId, "WOW"),
    ]);
    expect(responses.map((r) => r.status)).toEqual([200, 200, 200]);
    expect(
      await f.prisma.momentReaction.count({ where: { moment_id: moment.id } })
    ).toBe(1);

    // Removing twice is fine: the second call has nothing to remove.
    expect((await f.call("DELETE", reaction(moment.id), bobId)).status).toBe(
      200
    );
    expect((await f.call("DELETE", reaction(moment.id), bobId)).status).toBe(
      200
    );
  });

  it("returns 404 to an outsider on both routes and changes nothing", async () => {
    const { familyId, aliceId, bobId, outsiderId } = f.ids;
    const moment = await f.post(aliceId, familyId);
    await react(moment.id, bobId, "LIKE");

    const onlyBob = async () =>
      expect(
        await f.prisma.momentReaction.findMany({
          where: { moment_id: moment.id },
        })
      ).toEqual([
        expect.objectContaining({ user_id: bobId, reaction_type: "LIKE" }),
      ]);

    const put = await react(moment.id, outsiderId, "LOVE");
    expect(put.status).toBe(404);
    expect(await put.json()).toEqual(notFound);
    await onlyBob();

    const removed = await f.call("DELETE", reaction(moment.id), outsiderId);
    expect(removed.status).toBe(404);
    expect(await removed.json()).toEqual(notFound);
    await onlyBob();
  });

  it("returns 404 after the member left or the moment was deleted", async () => {
    const { familyId, aliceId, bobId } = f.ids;
    const moment = await f.post(aliceId, familyId);

    await f.leave(familyId, bobId);
    expect((await react(moment.id, bobId, "LIKE")).status).toBe(404);

    expect(
      (await f.call("DELETE", `/moments/${moment.id}`, aliceId)).status
    ).toBe(204);
    expect((await react(moment.id, aliceId, "LIKE")).status).toBe(404);
    expect((await f.call("DELETE", reaction(moment.id), aliceId)).status).toBe(
      404
    );
  });

  it("rejects an unknown reaction type", async () => {
    const { familyId, aliceId } = f.ids;
    const moment = await f.post(aliceId, familyId);

    expect((await react(moment.id, aliceId, "ANGRY")).status).toBe(400);
    expect((await f.call("PUT", reaction(moment.id), aliceId, {})).status).toBe(
      400
    );
  });
});
