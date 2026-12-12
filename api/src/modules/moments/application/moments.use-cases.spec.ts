import {
  ConflictError,
  ForbiddenError,
  NotFoundError,
  ValidationError,
} from "../../../shared/domain-error.js";
import { CreateMomentUseCase } from "./create-moment.use-case.js";
import { DeleteMomentUseCase } from "./delete-moment.use-case.js";
import {
  FakeClock,
  FakeIdGenerator,
  FakeMomentRepository,
  FakeMomentStore,
  createFakeAccessPolicy,
} from "./fakes.js";
import { ListFamilyMomentsUseCase } from "./list-family-moments.use-case.js";
import { UpdateMomentUseCase } from "./update-moment.use-case.js";

const FAMILY_A = "11111111-1111-4111-8111-111111111111";
const FAMILY_B = "22222222-2222-4222-8222-222222222222";
const AUTHOR = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
const OTHER_MEMBER = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";
const OUTSIDER = "cccccccc-cccc-4ccc-8ccc-cccccccccccc";
const MEDIA_1 = "dddddddd-dddd-4ddd-8ddd-dddddddddddd";
const MEDIA_OTHER_FAMILY = "eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee";
const MEDIA_OTHER_UPLOADER = "ffffffff-ffff-4fff-8fff-ffffffffffff";
const REQ_1 = "12345678-1234-4123-8123-123456789001";
const REQ_2 = "12345678-1234-4123-8123-123456789002";
const REQ_3 = "12345678-1234-4123-8123-123456789003";

function setup() {
  const store = new FakeMomentStore();
  store.addMember(FAMILY_A, AUTHOR);
  store.addMember(FAMILY_A, OTHER_MEMBER);
  store.addMember(FAMILY_B, OUTSIDER);

  store.addMedia({
    id: MEDIA_1,
    familyId: FAMILY_A,
    uploaderId: AUTHOR,
    mimeType: "image/jpeg",
    sizeBytes: 12000,
  });
  store.addMedia({
    id: MEDIA_OTHER_FAMILY,
    familyId: FAMILY_B,
    uploaderId: AUTHOR,
    mimeType: "image/jpeg",
    sizeBytes: 12000,
  });
  store.addMedia({
    id: MEDIA_OTHER_UPLOADER,
    familyId: FAMILY_A,
    uploaderId: OTHER_MEMBER,
    mimeType: "image/png",
    sizeBytes: 8000,
  });

  const clock = new FakeClock(new Date("2026-12-02T10:00:00.000Z"));
  const idGen = new FakeIdGenerator();
  const repo = new FakeMomentRepository(store);
  const access = createFakeAccessPolicy(store);

  return {
    store,
    clock,
    createMoment: new CreateMomentUseCase(repo, access, clock, idGen),
    updateMoment: new UpdateMomentUseCase(repo, clock),
    deleteMoment: new DeleteMomentUseCase(repo, clock),
    listMoments: new ListFamilyMomentsUseCase(repo, access),
  };
}

describe("Moments use cases (W2-T4)", () => {
  describe("CreateMomentUseCase", () => {
    it("creates a moment with default momentAt=clock.now(), optional place, and media", async () => {
      const { createMoment, clock } = setup();

      const res = await createMoment.execute({
        callerId: AUTHOR,
        familyId: FAMILY_A,
        requestId: REQ_1,
        caption: "  Sunset in Da Lat  ",
        mediaIds: [MEDIA_1, MEDIA_1],
        placeName: "  Ho Xuan Huong  ",
        lat: 11.9404,
        lon: 108.4583,
      });

      expect(res.created).toBe(true);
      expect(res.moment.familyId).toBe(FAMILY_A);
      expect(res.moment.authorId).toBe(AUTHOR);
      expect(res.moment.caption).toBe("Sunset in Da Lat");
      expect(res.moment.placeName).toBe("Ho Xuan Huong");
      expect(res.moment.lat).toBe(11.9404);
      expect(res.moment.lon).toBe(108.4583);
      expect(res.moment.momentAt).toEqual(clock.now());
      expect(res.moment.media).toHaveLength(1);
      expect(res.moment.media[0]?.id).toBe(MEDIA_1);
      expect(res.moment.commentCount).toBe(0);
      expect(res.moment.reactionCounts).toEqual({
        LIKE: 0,
        LOVE: 0,
        HAHA: 0,
        WOW: 0,
        SAD: 0,
      });
      expect(res.moment.myReaction).toBeNull();
    });

    it("uses client momentAt when provided", async () => {
      const { createMoment } = setup();
      const customTime = new Date("2026-12-01T15:00:00.000Z");

      const res = await createMoment.execute({
        callerId: AUTHOR,
        familyId: FAMILY_A,
        requestId: REQ_1,
        caption: "Yesterday",
        momentAt: customTime,
      });

      expect(res.moment.momentAt).toEqual(customTime);
    });

    it("is idempotent by (authorId, requestId) and does not create duplicates", async () => {
      const { createMoment, store } = setup();

      const first = await createMoment.execute({
        callerId: AUTHOR,
        familyId: FAMILY_A,
        requestId: REQ_1,
        caption: "Hello",
      });
      const retry = await createMoment.execute({
        callerId: AUTHOR,
        familyId: FAMILY_A,
        requestId: REQ_1,
        caption: "Hello",
      });

      expect(first.created).toBe(true);
      expect(retry.created).toBe(false);
      expect(retry.moment.id).toBe(first.moment.id);
      expect(store.moments.size).toBe(1);
    });

    it("rejects requestId reuse across a different family", async () => {
      const { createMoment, store } = setup();
      store.addMember(FAMILY_B, AUTHOR);

      await createMoment.execute({
        callerId: AUTHOR,
        familyId: FAMILY_A,
        requestId: REQ_1,
        caption: "In A",
      });

      await expect(
        createMoment.execute({
          callerId: AUTHOR,
          familyId: FAMILY_B,
          requestId: REQ_1,
          caption: "In B",
        })
      ).rejects.toThrow(ConflictError);
    });

    it("returns 404 NotFoundError for an outsider", async () => {
      const { createMoment } = setup();

      await expect(
        createMoment.execute({
          callerId: OUTSIDER,
          familyId: FAMILY_A,
          requestId: REQ_1,
          caption: "Intruder",
        })
      ).rejects.toThrow(NotFoundError);
    });

    it("rejects mediaIds from another family with 404 NotFoundError", async () => {
      const { createMoment } = setup();

      await expect(
        createMoment.execute({
          callerId: AUTHOR,
          familyId: FAMILY_A,
          requestId: REQ_1,
          mediaIds: [MEDIA_OTHER_FAMILY],
        })
      ).rejects.toThrow(NotFoundError);
    });

    it("rejects mediaIds uploaded by another user with 403 ForbiddenError", async () => {
      const { createMoment } = setup();

      await expect(
        createMoment.execute({
          callerId: AUTHOR,
          familyId: FAMILY_A,
          requestId: REQ_1,
          mediaIds: [MEDIA_OTHER_UPLOADER],
        })
      ).rejects.toThrow(ForbiddenError);
    });

    it("rejects an empty moment without caption or media", async () => {
      const { createMoment } = setup();

      await expect(
        createMoment.execute({
          callerId: AUTHOR,
          familyId: FAMILY_A,
          requestId: REQ_1,
          caption: "   ",
        })
      ).rejects.toThrow(ValidationError);
    });
  });

  describe("UpdateMomentUseCase & DeleteMomentUseCase", () => {
    it("allows the author to update and soft-delete their own moment", async () => {
      const { createMoment, updateMoment, deleteMoment, clock } = setup();
      const { moment } = await createMoment.execute({
        callerId: AUTHOR,
        familyId: FAMILY_A,
        requestId: REQ_1,
        caption: "Initial",
      });

      clock.advanceMs(5000);
      const updated = await updateMoment.execute({
        callerId: AUTHOR,
        momentId: moment.id,
        caption: "Edited",
        placeName: null,
      });

      expect(updated.caption).toBe("Edited");
      expect(updated.updatedAt).toEqual(clock.now());

      clock.advanceMs(5000);
      await deleteMoment.execute({ callerId: AUTHOR, momentId: moment.id });

      await expect(
        updateMoment.execute({
          callerId: AUTHOR,
          momentId: moment.id,
          caption: "After delete",
        })
      ).rejects.toThrow(NotFoundError);
    });

    it("rejects clearing caption on a text-only moment but allows it when media is attached", async () => {
      const { createMoment, updateMoment } = setup();
      const { moment: textOnly } = await createMoment.execute({
        callerId: AUTHOR,
        familyId: FAMILY_A,
        requestId: REQ_1,
        caption: "Text only",
      });

      await expect(
        updateMoment.execute({
          callerId: AUTHOR,
          momentId: textOnly.id,
          caption: null,
        })
      ).rejects.toThrow(ValidationError);

      await expect(
        updateMoment.execute({
          callerId: AUTHOR,
          momentId: textOnly.id,
          caption: "   ",
        })
      ).rejects.toThrow(ValidationError);

      const updatedPlace = await updateMoment.execute({
        callerId: AUTHOR,
        momentId: textOnly.id,
        placeName: "Da Lat",
      });
      expect(updatedPlace.caption).toBe("Text only");
      expect(updatedPlace.placeName).toBe("Da Lat");

      const { moment: withMedia } = await createMoment.execute({
        callerId: AUTHOR,
        familyId: FAMILY_A,
        requestId: REQ_2,
        caption: "Photo caption",
        mediaIds: [MEDIA_1],
      });

      const clearedCaption = await updateMoment.execute({
        callerId: AUTHOR,
        momentId: withMedia.id,
        caption: "   ",
      });
      expect(clearedCaption.caption).toBeNull();
      expect(clearedCaption.media).toHaveLength(1);
    });

    it("returns 403 ForbiddenError when another family member tries to edit or delete", async () => {
      const { createMoment, updateMoment, deleteMoment } = setup();
      const { moment } = await createMoment.execute({
        callerId: AUTHOR,
        familyId: FAMILY_A,
        requestId: REQ_1,
        caption: "Author post",
      });

      await expect(
        updateMoment.execute({
          callerId: OTHER_MEMBER,
          momentId: moment.id,
          caption: "Hijack",
        })
      ).rejects.toThrow(ForbiddenError);

      await expect(
        deleteMoment.execute({ callerId: OTHER_MEMBER, momentId: moment.id })
      ).rejects.toThrow(ForbiddenError);
    });

    it("returns 404 NotFoundError when an outsider tries to edit or delete", async () => {
      const { createMoment, updateMoment, deleteMoment } = setup();
      const { moment } = await createMoment.execute({
        callerId: AUTHOR,
        familyId: FAMILY_A,
        requestId: REQ_1,
        caption: "Author post",
      });

      await expect(
        updateMoment.execute({
          callerId: OUTSIDER,
          momentId: moment.id,
          caption: "Hijack",
        })
      ).rejects.toThrow(NotFoundError);

      await expect(
        deleteMoment.execute({ callerId: OUTSIDER, momentId: moment.id })
      ).rejects.toThrow(NotFoundError);
    });
  });

  describe("ListFamilyMomentsUseCase", () => {
    it("paginates newest-first with stable cursor and skips soft-deleted moments", async () => {
      const { createMoment, deleteMoment, listMoments, clock } = setup();

      const m1 = (
        await createMoment.execute({
          callerId: AUTHOR,
          familyId: FAMILY_A,
          requestId: REQ_1,
          caption: "First",
        })
      ).moment;

      clock.advanceMs(1000);
      const m2 = (
        await createMoment.execute({
          callerId: AUTHOR,
          familyId: FAMILY_A,
          requestId: REQ_2,
          caption: "Second (will be deleted)",
        })
      ).moment;

      clock.advanceMs(1000);
      const m3 = (
        await createMoment.execute({
          callerId: AUTHOR,
          familyId: FAMILY_A,
          requestId: REQ_3,
          caption: "Third",
        })
      ).moment;

      await deleteMoment.execute({ callerId: AUTHOR, momentId: m2.id });

      const page1 = await listMoments.execute({
        callerId: OTHER_MEMBER,
        familyId: FAMILY_A,
        limit: 1,
      });

      expect(page1.items.map((i) => i.id)).toEqual([m3.id]);
      expect(page1.nextCursor).not.toBeNull();

      const page2 = await listMoments.execute({
        callerId: OTHER_MEMBER,
        familyId: FAMILY_A,
        limit: 1,
        cursor: page1.nextCursor!,
      });

      expect(page2.items.map((i) => i.id)).toEqual([m1.id]);
      expect(page2.nextCursor).toBeNull();
    });

    it("returns 404 NotFoundError for an outsider", async () => {
      const { listMoments } = setup();

      await expect(
        listMoments.execute({
          callerId: OUTSIDER,
          familyId: FAMILY_A,
        })
      ).rejects.toThrow(NotFoundError);
    });
  });
});
