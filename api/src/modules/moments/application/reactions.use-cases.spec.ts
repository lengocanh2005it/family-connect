import { NotFoundError } from "../../../shared/domain-error.js";
import { CreateMomentUseCase } from "./create-moment.use-case.js";
import { DeleteMomentUseCase } from "./delete-moment.use-case.js";
import {
  FakeClock,
  FakeIdGenerator,
  FakeMomentReactionRepository,
  FakeMomentRepository,
  FakeMomentStore,
  createFakeAccessPolicy,
} from "./fakes.js";
import { ListFamilyMomentsUseCase } from "./list-family-moments.use-case.js";
import { RemoveReactionUseCase } from "./remove-reaction.use-case.js";
import { SetReactionUseCase } from "./set-reaction.use-case.js";

const FAMILY_A = "11111111-1111-4111-8111-111111111111";
const FAMILY_B = "22222222-2222-4222-8222-222222222222";
const AUTHOR = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
const MEMBER = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";
const OUTSIDER = "cccccccc-cccc-4ccc-8ccc-cccccccccccc";
const REQ_1 = "12345678-1234-4123-8123-123456789001";

const ZERO = { LIKE: 0, LOVE: 0, HAHA: 0, WOW: 0, SAD: 0 };

async function setup() {
  const store = new FakeMomentStore();
  store.addMember(FAMILY_A, AUTHOR);
  store.addMember(FAMILY_A, MEMBER);
  store.addMember(FAMILY_B, OUTSIDER);

  const clock = new FakeClock();
  const moments = new FakeMomentRepository(store);
  const reactions = new FakeMomentReactionRepository(store);
  const access = createFakeAccessPolicy(store);
  const { moment } = await new CreateMomentUseCase(
    moments,
    access,
    clock,
    new FakeIdGenerator()
  ).execute({
    callerId: AUTHOR,
    familyId: FAMILY_A,
    requestId: REQ_1,
    caption: "Dinner",
  });

  return {
    store,
    momentId: moment.id,
    set: new SetReactionUseCase(moments, reactions, clock),
    remove: new RemoveReactionUseCase(moments, reactions),
    list: new ListFamilyMomentsUseCase(moments, access),
    deleteMoment: new DeleteMomentUseCase(moments, clock),
  };
}

describe("Reaction use cases (W3-H6)", () => {
  describe("SetReactionUseCase", () => {
    it("adds the caller's reaction and returns the counts", async () => {
      const { set, momentId } = await setup();

      const summary = await set.execute({
        callerId: MEMBER,
        momentId,
        type: "LOVE",
      });

      expect(summary).toEqual({ counts: { ...ZERO, LOVE: 1 }, mine: "LOVE" });
    });

    it("changes the type instead of adding a second reaction", async () => {
      const { set, momentId } = await setup();
      await set.execute({ callerId: MEMBER, momentId, type: "LIKE" });

      const summary = await set.execute({
        callerId: MEMBER,
        momentId,
        type: "WOW",
      });

      expect(summary).toEqual({ counts: { ...ZERO, WOW: 1 }, mine: "WOW" });
    });

    it("changes nothing when the same type is sent again", async () => {
      const { set, momentId } = await setup();
      await set.execute({ callerId: MEMBER, momentId, type: "HAHA" });

      const summary = await set.execute({
        callerId: MEMBER,
        momentId,
        type: "HAHA",
      });

      expect(summary).toEqual({ counts: { ...ZERO, HAHA: 1 }, mine: "HAHA" });
    });

    it("counts each member once and reports only the caller's own reaction", async () => {
      const { set, momentId } = await setup();
      await set.execute({ callerId: AUTHOR, momentId, type: "LIKE" });

      const summary = await set.execute({
        callerId: MEMBER,
        momentId,
        type: "LIKE",
      });

      expect(summary).toEqual({ counts: { ...ZERO, LIKE: 2 }, mine: "LIKE" });
    });

    it("returns 404 to a member of another family and stores nothing", async () => {
      const { set, store, momentId } = await setup();

      await expect(
        set.execute({ callerId: OUTSIDER, momentId, type: "LIKE" })
      ).rejects.toBeInstanceOf(NotFoundError);
      expect(store.reactions.size).toBe(0);
    });

    it("returns 404 to a member who left the family", async () => {
      const { set, store, momentId } = await setup();
      store.removeMember(FAMILY_A, MEMBER);

      await expect(
        set.execute({ callerId: MEMBER, momentId, type: "LIKE" })
      ).rejects.toBeInstanceOf(NotFoundError);
      expect(store.reactions.size).toBe(0);
    });

    it("returns 404 for a deleted moment", async () => {
      const { set, deleteMoment, momentId } = await setup();
      await deleteMoment.execute({ callerId: AUTHOR, momentId });

      await expect(
        set.execute({ callerId: MEMBER, momentId, type: "LIKE" })
      ).rejects.toBeInstanceOf(NotFoundError);
    });
  });

  describe("RemoveReactionUseCase", () => {
    it("removes the caller's reaction and leaves the others", async () => {
      const { set, remove, momentId } = await setup();
      await set.execute({ callerId: AUTHOR, momentId, type: "SAD" });
      await set.execute({ callerId: MEMBER, momentId, type: "SAD" });

      const summary = await remove.execute({ callerId: MEMBER, momentId });

      expect(summary).toEqual({ counts: { ...ZERO, SAD: 1 }, mine: null });
    });

    it("succeeds when the caller has no reaction", async () => {
      const { remove, momentId } = await setup();

      const summary = await remove.execute({ callerId: MEMBER, momentId });

      expect(summary).toEqual({ counts: ZERO, mine: null });
    });

    it("returns 404 to a member of another family and keeps the reactions", async () => {
      const { set, remove, store, momentId } = await setup();
      await set.execute({ callerId: MEMBER, momentId, type: "LIKE" });

      await expect(
        remove.execute({ callerId: OUTSIDER, momentId })
      ).rejects.toBeInstanceOf(NotFoundError);
      expect(store.reactions.size).toBe(1);
    });
  });

  describe("feed", () => {
    it("shows the counts to everyone and each member's own reaction", async () => {
      const { set, list, momentId } = await setup();
      await set.execute({ callerId: AUTHOR, momentId, type: "LOVE" });
      await set.execute({ callerId: MEMBER, momentId, type: "LIKE" });

      const asAuthor = await list.execute({
        callerId: AUTHOR,
        familyId: FAMILY_A,
      });
      const asMember = await list.execute({
        callerId: MEMBER,
        familyId: FAMILY_A,
      });

      expect(asAuthor.items[0]?.reactionCounts).toEqual({
        ...ZERO,
        LIKE: 1,
        LOVE: 1,
      });
      expect(asAuthor.items[0]?.myReaction).toBe("LOVE");
      expect(asMember.items[0]?.myReaction).toBe("LIKE");
    });
  });
});
