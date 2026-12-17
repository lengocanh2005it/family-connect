import { jest } from "@jest/globals";
import {
  GoneError,
  ForbiddenError,
  NotFoundError,
  ValidationError,
} from "../../../shared/domain-error.js";
import type { NotificationPort } from "../../notifications/application/notification.port.js";
import type { HintPublisher } from "../../realtime/application/hint-publisher.js";
import {
  ClientCommentIdReusedError,
  CreateCommentUseCase,
} from "./create-comment.use-case.js";
import { CreateMomentUseCase } from "./create-moment.use-case.js";
import { DeleteCommentUseCase } from "./delete-comment.use-case.js";
import { DeleteMomentUseCase } from "./delete-moment.use-case.js";
import {
  FakeClock,
  FakeIdGenerator,
  FakeMomentCommentRepository,
  FakeMomentRepository,
  FakeMomentStore,
  createFakeAccessPolicy,
} from "./fakes.js";
import { ListMomentCommentsUseCase } from "./list-moment-comments.use-case.js";
import { UpdateCommentUseCase } from "./update-comment.use-case.js";

const FAMILY_A = "11111111-1111-4111-8111-111111111111";
const FAMILY_B = "22222222-2222-4222-8222-222222222222";
const MOMENT_AUTHOR = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
const COMMENT_AUTHOR = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb";
const OUTSIDER = "cccccccc-cccc-4ccc-8ccc-cccccccccccc";
const REQ_1 = "12345678-1234-4123-8123-123456789001";

function setup() {
  const store = new FakeMomentStore();
  store.addMember(FAMILY_A, MOMENT_AUTHOR);
  store.addMember(FAMILY_A, COMMENT_AUTHOR);
  store.addMember(FAMILY_B, OUTSIDER);

  const clock = new FakeClock(new Date("2026-12-02T10:00:00.000Z"));
  const idGen = new FakeIdGenerator();
  const momentRepo = new FakeMomentRepository(store);
  const commentRepo = new FakeMomentCommentRepository(store);
  const access = createFakeAccessPolicy(store);
  const notifications = {
    notify: jest.fn<NotificationPort["notify"]>(),
    conversationRead: jest.fn<NotificationPort["conversationRead"]>(),
    entityDeleted: jest.fn<NotificationPort["entityDeleted"]>(),
  };
  notifications.notify.mockResolvedValue([]);
  const hints = {
    publishToFamily: jest.fn<HintPublisher["publishToFamily"]>(),
    publishToConversation: jest.fn<HintPublisher["publishToConversation"]>(),
    publishToProfiles: jest.fn<HintPublisher["publishToProfiles"]>(),
  };

  return {
    store,
    clock,
    notifications,
    hints,
    createMoment: new CreateMomentUseCase(momentRepo, access, clock, idGen),
    deleteMoment: new DeleteMomentUseCase(momentRepo, clock),
    createComment: new CreateCommentUseCase(
      momentRepo,
      commentRepo,
      notifications,
      hints,
      clock,
      idGen
    ),
    updateComment: new UpdateCommentUseCase(commentRepo, clock),
    deleteComment: new DeleteCommentUseCase(commentRepo, clock),
    listComments: new ListMomentCommentsUseCase(momentRepo, commentRepo),
  };
}

describe("Comments use cases (W2-T5)", () => {
  describe("CreateCommentUseCase", () => {
    it("creates a trimmed comment and notifies the moment author", async () => {
      const { createMoment, createComment, notifications, hints } = setup();
      const { moment } = await createMoment.execute({
        callerId: MOMENT_AUTHOR,
        familyId: FAMILY_A,
        requestId: REQ_1,
        caption: "Family dinner",
      });

      const comment = await createComment.execute({
        callerId: COMMENT_AUTHOR,
        momentId: moment.id,
        body: "  Looks delicious!  ",
      });

      expect(comment.momentId).toBe(moment.id);
      expect(comment.authorId).toBe(COMMENT_AUTHOR);
      expect(comment.body).toBe("Looks delicious!");
      expect(notifications.notify).toHaveBeenCalledTimes(1);
      expect(notifications.notify).toHaveBeenCalledWith({
        type: "COMMENT_ADDED",
        familyId: FAMILY_A,
        actorId: COMMENT_AUTHOR,
        entityId: comment.id,
        parentId: moment.id,
        recipientIds: [MOMENT_AUTHOR],
        occurredAt: comment.createdAt,
      });
      expect(hints.publishToProfiles).not.toHaveBeenCalled();
    });

    it("publishes a hint to each recipient the inbox row was written for", async () => {
      const { createMoment, createComment, notifications, hints } = setup();
      notifications.notify.mockResolvedValue([
        { recipientId: MOMENT_AUTHOR, notificationId: "notification-1" },
      ]);
      const { moment } = await createMoment.execute({
        callerId: MOMENT_AUTHOR,
        familyId: FAMILY_A,
        requestId: REQ_1,
        caption: "Family dinner",
      });

      const comment = await createComment.execute({
        callerId: COMMENT_AUTHOR,
        momentId: moment.id,
        body: "Nice",
      });

      expect(hints.publishToProfiles).toHaveBeenCalledWith([MOMENT_AUTHOR], {
        type: "notification.created",
        notificationId: "notification-1",
        occurredAt: comment.createdAt,
      });
    });

    it("still creates the comment when the notification fails", async () => {
      const { createMoment, createComment, notifications } = setup();
      notifications.notify.mockRejectedValue(new Error("inbox down"));
      const { moment } = await createMoment.execute({
        callerId: MOMENT_AUTHOR,
        familyId: FAMILY_A,
        requestId: REQ_1,
        caption: "Family dinner",
      });

      const comment = await createComment.execute({
        callerId: COMMENT_AUTHOR,
        momentId: moment.id,
        body: "Still saved",
      });

      expect(comment.body).toBe("Still saved");
    });

    it("returns the stored comment on a replay with the same key and text, and notifies once", async () => {
      const { createMoment, createComment, notifications } = setup();
      const { moment } = await createMoment.execute({
        callerId: MOMENT_AUTHOR,
        familyId: FAMILY_A,
        requestId: REQ_1,
        caption: "Family dinner",
      });
      const command = {
        callerId: COMMENT_AUTHOR,
        momentId: moment.id,
        body: "Nice",
        clientCommentId: "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
      };

      const first = await createComment.execute(command);
      const replay = await createComment.execute({ ...command });

      expect(replay).toEqual(first);
      expect(notifications.notify).toHaveBeenCalledTimes(1);
    });

    it("rejects a reused key with another text", async () => {
      const { createMoment, createComment } = setup();
      const { moment } = await createMoment.execute({
        callerId: MOMENT_AUTHOR,
        familyId: FAMILY_A,
        requestId: REQ_1,
        caption: "Family dinner",
      });
      const clientCommentId = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
      await createComment.execute({
        callerId: COMMENT_AUTHOR,
        momentId: moment.id,
        body: "First",
        clientCommentId,
      });

      await expect(
        createComment.execute({
          callerId: COMMENT_AUTHOR,
          momentId: moment.id,
          body: "Changed",
          clientCommentId,
        })
      ).rejects.toBeInstanceOf(ClientCommentIdReusedError);
    });

    it("does not revive a deleted comment on a late retry", async () => {
      const { createMoment, createComment, deleteComment } = setup();
      const { moment } = await createMoment.execute({
        callerId: MOMENT_AUTHOR,
        familyId: FAMILY_A,
        requestId: REQ_1,
        caption: "Family dinner",
      });
      const command = {
        callerId: COMMENT_AUTHOR,
        momentId: moment.id,
        body: "Gone soon",
        clientCommentId: "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
      };
      const stored = await createComment.execute(command);
      await deleteComment.execute({
        callerId: COMMENT_AUTHOR,
        commentId: stored.id,
      });

      await expect(createComment.execute(command)).rejects.toBeInstanceOf(
        GoneError
      );
    });

    it("rejects blank comment body with ValidationError", async () => {
      const { createMoment, createComment } = setup();
      const { moment } = await createMoment.execute({
        callerId: MOMENT_AUTHOR,
        familyId: FAMILY_A,
        requestId: REQ_1,
        caption: "Family dinner",
      });

      await expect(
        createComment.execute({
          callerId: COMMENT_AUTHOR,
          momentId: moment.id,
          body: "   ",
        })
      ).rejects.toThrow(ValidationError);
    });

    it("returns 404 NotFoundError for an outsider or soft-deleted moment", async () => {
      const { createMoment, deleteMoment, createComment } = setup();
      const { moment } = await createMoment.execute({
        callerId: MOMENT_AUTHOR,
        familyId: FAMILY_A,
        requestId: REQ_1,
        caption: "Family dinner",
      });

      await expect(
        createComment.execute({
          callerId: OUTSIDER,
          momentId: moment.id,
          body: "Intruder comment",
        })
      ).rejects.toThrow(NotFoundError);

      await deleteMoment.execute({
        callerId: MOMENT_AUTHOR,
        momentId: moment.id,
      });

      await expect(
        createComment.execute({
          callerId: COMMENT_AUTHOR,
          momentId: moment.id,
          body: "Too late",
        })
      ).rejects.toThrow(NotFoundError);
    });
  });

  describe("UpdateCommentUseCase & DeleteCommentUseCase", () => {
    it("allows comment author to edit and soft-delete their own comment", async () => {
      const {
        createMoment,
        createComment,
        updateComment,
        deleteComment,
        clock,
      } = setup();
      const { moment } = await createMoment.execute({
        callerId: MOMENT_AUTHOR,
        familyId: FAMILY_A,
        requestId: REQ_1,
        caption: "Post",
      });
      const comment = await createComment.execute({
        callerId: COMMENT_AUTHOR,
        momentId: moment.id,
        body: "First",
      });

      clock.advanceMs(2000);
      const updated = await updateComment.execute({
        callerId: COMMENT_AUTHOR,
        commentId: comment.id,
        body: "  Updated  ",
      });
      expect(updated.body).toBe("Updated");
      expect(updated.updatedAt).toEqual(clock.now());

      await deleteComment.execute({
        callerId: COMMENT_AUTHOR,
        commentId: comment.id,
      });

      await expect(
        updateComment.execute({
          callerId: COMMENT_AUTHOR,
          commentId: comment.id,
          body: "After delete",
        })
      ).rejects.toThrow(NotFoundError);
    });

    it("returns 403 ForbiddenError when another family member tries to edit or delete", async () => {
      const { createMoment, createComment, updateComment, deleteComment } =
        setup();
      const { moment } = await createMoment.execute({
        callerId: MOMENT_AUTHOR,
        familyId: FAMILY_A,
        requestId: REQ_1,
        caption: "Post",
      });
      const comment = await createComment.execute({
        callerId: COMMENT_AUTHOR,
        momentId: moment.id,
        body: "My comment",
      });

      await expect(
        updateComment.execute({
          callerId: MOMENT_AUTHOR,
          commentId: comment.id,
          body: "Hijack",
        })
      ).rejects.toThrow(ForbiddenError);

      await expect(
        deleteComment.execute({
          callerId: MOMENT_AUTHOR,
          commentId: comment.id,
        })
      ).rejects.toThrow(ForbiddenError);
    });

    it("returns 404 NotFoundError when an outsider tries to edit or delete", async () => {
      const { createMoment, createComment, updateComment, deleteComment } =
        setup();
      const { moment } = await createMoment.execute({
        callerId: MOMENT_AUTHOR,
        familyId: FAMILY_A,
        requestId: REQ_1,
        caption: "Post",
      });
      const comment = await createComment.execute({
        callerId: COMMENT_AUTHOR,
        momentId: moment.id,
        body: "My comment",
      });

      await expect(
        updateComment.execute({
          callerId: OUTSIDER,
          commentId: comment.id,
          body: "Hijack",
        })
      ).rejects.toThrow(NotFoundError);

      await expect(
        deleteComment.execute({
          callerId: OUTSIDER,
          commentId: comment.id,
        })
      ).rejects.toThrow(NotFoundError);
    });
  });

  describe("ListMomentCommentsUseCase", () => {
    it("paginates comments with cursor and hides soft-deleted comments", async () => {
      const {
        createMoment,
        createComment,
        deleteComment,
        listComments,
        clock,
      } = setup();
      const { moment } = await createMoment.execute({
        callerId: MOMENT_AUTHOR,
        familyId: FAMILY_A,
        requestId: REQ_1,
        caption: "Post",
      });

      const c1 = await createComment.execute({
        callerId: COMMENT_AUTHOR,
        momentId: moment.id,
        body: "C1",
      });
      clock.advanceMs(1000);
      const c2 = await createComment.execute({
        callerId: MOMENT_AUTHOR,
        momentId: moment.id,
        body: "C2 (deleted)",
      });
      clock.advanceMs(1000);
      const c3 = await createComment.execute({
        callerId: COMMENT_AUTHOR,
        momentId: moment.id,
        body: "C3",
      });

      await deleteComment.execute({
        callerId: MOMENT_AUTHOR,
        commentId: c2.id,
      });

      const page1 = await listComments.execute({
        callerId: MOMENT_AUTHOR,
        momentId: moment.id,
        limit: 1,
      });
      expect(page1.items.map((c) => c.id)).toEqual([c1.id]);
      expect(page1.nextCursor).not.toBeNull();

      const page2 = await listComments.execute({
        callerId: MOMENT_AUTHOR,
        momentId: moment.id,
        limit: 1,
        cursor: page1.nextCursor!,
      });
      expect(page2.items.map((c) => c.id)).toEqual([c3.id]);
      expect(page2.nextCursor).toBeNull();
    });

    it("returns 404 NotFoundError for an outsider", async () => {
      const { createMoment, listComments } = setup();
      const { moment } = await createMoment.execute({
        callerId: MOMENT_AUTHOR,
        familyId: FAMILY_A,
        requestId: REQ_1,
        caption: "Post",
      });

      await expect(
        listComments.execute({
          callerId: OUTSIDER,
          momentId: moment.id,
        })
      ).rejects.toThrow(NotFoundError);
    });
  });
});
