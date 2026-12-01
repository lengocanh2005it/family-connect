import { NotFoundError } from "../../../shared/domain-error.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import {
  FakeClock,
  FakeFamilyRepository,
} from "../../location/application/fakes.js";
import { InMemoryMoments } from "./moment.fakes.js";
import { InMemoryReactions } from "./reaction.fakes.js";
import {
  RemoveReactionUseCase,
  SetReactionUseCase,
} from "./reaction.use-cases.js";

const FAMILY = "family-1";
const ALICE = "alice";
const BOB = "bob";
const OUTSIDER = "mallory";
const MOMENT = "moment-1";
const T0 = new Date("2026-12-01T09:00:00Z");
const ZERO = { LIKE: 0, LOVE: 0, HAHA: 0, WOW: 0, SAD: 0 };

function setup() {
  const families = new FakeFamilyRepository();
  families.addMember(FAMILY, ALICE);
  families.addMember(FAMILY, BOB);
  families.addMember("family-2", OUTSIDER);
  const policy = new FamilyAccessPolicy(families);
  const moments = new InMemoryMoments(families);
  moments.rows.push({
    id: MOMENT,
    familyId: FAMILY,
    authorId: ALICE,
    requestId: "req-m",
    caption: null,
    place: null,
    mediaIds: ["photo-1"],
    momentAt: T0,
    createdAt: T0,
    updatedAt: T0,
    deletedAt: null,
    reactions: [],
  });
  const reactions = new InMemoryReactions(moments);
  return {
    moments,
    set: new SetReactionUseCase(policy, moments, reactions, new FakeClock(T0)),
    remove: new RemoveReactionUseCase(policy, moments, reactions),
  };
}

describe("SetReactionUseCase", () => {
  it("adds the caller's reaction and returns the counts", async () => {
    const { set } = setup();

    await set.execute(ALICE, MOMENT, "LOVE");
    const summary = await set.execute(BOB, MOMENT, "LOVE");

    expect(summary).toEqual({ counts: { ...ZERO, LOVE: 2 }, mine: "LOVE" });
  });

  it("keeps one reaction per user: a new type replaces the old one", async () => {
    const { set, moments } = setup();

    await set.execute(BOB, MOMENT, "LOVE");
    const summary = await set.execute(BOB, MOMENT, "HAHA");

    expect(summary).toEqual({ counts: { ...ZERO, HAHA: 1 }, mine: "HAHA" });
    expect(moments.rows[0]?.reactions).toEqual([{ userId: BOB, type: "HAHA" }]);
  });

  it("is idempotent: the same reaction twice counts once", async () => {
    const { set } = setup();

    await set.execute(BOB, MOMENT, "WOW");
    const summary = await set.execute(BOB, MOMENT, "WOW");

    expect(summary.counts.WOW).toBe(1);
  });

  it("gives an outsider 404 and changes nothing", async () => {
    const { set, moments } = setup();

    await expect(set.execute(OUTSIDER, MOMENT, "LIKE")).rejects.toBeInstanceOf(
      NotFoundError
    );
    expect(moments.rows[0]?.reactions).toEqual([]);
  });

  it("gives 404 on a deleted moment", async () => {
    const { set, moments } = setup();
    moments.rows[0]!.deletedAt = T0;

    await expect(set.execute(BOB, MOMENT, "LIKE")).rejects.toBeInstanceOf(
      NotFoundError
    );
  });
});

describe("RemoveReactionUseCase", () => {
  it("removes only the caller's reaction", async () => {
    const { set, remove } = setup();
    await set.execute(ALICE, MOMENT, "SAD");
    await set.execute(BOB, MOMENT, "SAD");

    const summary = await remove.execute(BOB, MOMENT);

    expect(summary).toEqual({ counts: { ...ZERO, SAD: 1 }, mine: null });
  });

  it("is a no-op when the caller has no reaction", async () => {
    const { remove } = setup();

    await expect(remove.execute(BOB, MOMENT)).resolves.toEqual({
      counts: ZERO,
      mine: null,
    });
  });

  it("gives an outsider 404 and leaves the reactions alone", async () => {
    const { set, remove, moments } = setup();
    await set.execute(BOB, MOMENT, "LIKE");

    await expect(remove.execute(OUTSIDER, MOMENT)).rejects.toBeInstanceOf(
      NotFoundError
    );
    expect(moments.rows[0]?.reactions).toHaveLength(1);
  });
});
