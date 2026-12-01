import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import {
  ConflictError,
  ForbiddenError,
  NotFoundError,
  ValidationError,
} from "../../../shared/domain-error.js";
import { IdGenerator } from "../../../shared/id-generator.js";
import { TransactionRunner } from "../../../shared/transaction-runner.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import { NotificationPort } from "../../notifications/application/notification.port.js";
import { decodeFeedCursor, encodeFeedCursor } from "../domain/feed-cursor.js";
import { toCommentBody } from "../domain/moment-rules.js";
import { CommentRecord, CommentRepository } from "./comment.repository.js";
import { MomentRepository } from "./moment.repository.js";
import { DEFAULT_FEED_PAGE } from "./moment-reads.use-cases.js";

// Presentation validates the body against the same limit.
export { MAX_COMMENT_LENGTH } from "../domain/moment-rules.js";

class RequestIdConflictError extends ConflictError {
  override readonly code = "REQUEST_ID_CONFLICT";
}

export type AddCommentCommand = {
  /** From the JWT, never from the body. */
  callerId: string;
  momentId: string;
  requestId: string;
  body: string;
};

/**
 * W2-T5 (F14): comments on a live moment the caller can see. Idempotent by
 * (caller, requestId): a retry returns the first comment and adds nothing.
 */
@Injectable()
export class AddCommentUseCase {
  constructor(
    private readonly familyAccess: FamilyAccessPolicy,
    private readonly moments: MomentRepository,
    private readonly comments: CommentRepository,
    private readonly ids: IdGenerator,
    private readonly clock: Clock,
    private readonly transactions: TransactionRunner,
    private readonly notifications: NotificationPort
  ) {}

  async execute(
    command: AddCommentCommand
  ): Promise<{ comment: CommentRecord; created: boolean }> {
    const { callerId, momentId } = command;
    // 404 for an outsider, an unknown or a deleted moment alike.
    const moment = await this.familyAccess.requireAccessible(
      this.moments.findForActiveMember(momentId, callerId)
    );
    const body = toCommentBody(command.body);
    // Insert and notify commit together, and only a real insert notifies,
    // so a retry neither loses nor repeats the inbox row (#43).
    const { comment, created } = await this.transactions.run(async (tx) => {
      const result = await this.comments.insertOnce(
        {
          id: this.ids.next(),
          momentId,
          authorId: callerId,
          requestId: command.requestId,
          body,
          createdAt: this.clock.now(),
        },
        tx
      );
      if (result.created && moment.authorId !== callerId) {
        await this.notifications.notify(
          {
            type: "COMMENT_ADDED",
            familyId: moment.familyId,
            actorId: callerId,
            entityId: result.comment.id,
            parentId: momentId,
            recipientIds: [moment.authorId],
            occurredAt: result.comment.createdAt,
          },
          tx
        );
      }
      return result;
    });
    if (!created) {
      if (comment.momentId !== momentId || comment.body !== body) {
        throw new RequestIdConflictError(
          "Request ID was used for another comment"
        );
      }
      if (comment.deletedAt) throw new NotFoundError("Not found");
    }
    return { comment, created };
  }
}

export type CommentPage = { items: CommentRecord[]; nextCursor: string | null };

/** W2-T5: a moment's comments, oldest first, one cursor page at a time. */
@Injectable()
export class ListCommentsUseCase {
  constructor(
    private readonly familyAccess: FamilyAccessPolicy,
    private readonly moments: MomentRepository,
    private readonly comments: CommentRepository
  ) {}

  async execute(
    callerId: string,
    momentId: string,
    query: { cursor?: string; limit?: number }
  ): Promise<CommentPage> {
    // Access first: an outsider gets 404 whatever cursor it sends.
    await this.familyAccess.requireAccessible(
      this.moments.findForActiveMember(momentId, callerId)
    );
    const after =
      query.cursor === undefined ? null : decodeFeedCursor(query.cursor);
    if (query.cursor !== undefined && after === null) {
      throw new ValidationError("Invalid cursor");
    }
    const limit = query.limit ?? DEFAULT_FEED_PAGE;
    const rows = await this.comments.listForMoment(
      momentId,
      callerId,
      after,
      limit + 1
    );
    const items = rows.slice(0, limit);
    const last = items.at(-1);
    return {
      items,
      nextCursor: rows.length > limit && last ? encodeFeedCursor(last) : null,
    };
  }
}

/** 404 unless visible to the caller; 403 when someone else wrote it. */
async function requireOwnComment(
  familyAccess: FamilyAccessPolicy,
  comments: CommentRepository,
  callerId: string,
  momentId: string,
  commentId: string
): Promise<CommentRecord> {
  const comment = await familyAccess.requireAccessible(
    comments.findForActiveMember(commentId, momentId, callerId)
  );
  if (comment.authorId !== callerId) {
    throw new ForbiddenError("Only the author can change this comment");
  }
  return comment;
}

/** W2-T5: the author edits the body of their own comment. */
@Injectable()
export class EditCommentUseCase {
  constructor(
    private readonly familyAccess: FamilyAccessPolicy,
    private readonly comments: CommentRepository,
    private readonly clock: Clock
  ) {}

  async execute(
    callerId: string,
    momentId: string,
    commentId: string,
    body: string
  ): Promise<CommentRecord> {
    await requireOwnComment(
      this.familyAccess,
      this.comments,
      callerId,
      momentId,
      commentId
    );
    const updated = await this.comments.updateBody(
      commentId,
      toCommentBody(body),
      this.clock.now()
    );
    if (!updated) throw new NotFoundError("Not found");
    return updated;
  }
}

/** W2-T5: the author soft-deletes their own comment. */
@Injectable()
export class DeleteCommentUseCase {
  constructor(
    private readonly familyAccess: FamilyAccessPolicy,
    private readonly comments: CommentRepository,
    private readonly clock: Clock,
    private readonly transactions: TransactionRunner,
    private readonly notifications: NotificationPort
  ) {}

  async execute(
    callerId: string,
    momentId: string,
    commentId: string
  ): Promise<void> {
    await requireOwnComment(
      this.familyAccess,
      this.comments,
      callerId,
      momentId,
      commentId
    );
    await this.transactions.run(async (tx) => {
      if (!(await this.comments.softDelete(commentId, this.clock.now(), tx))) {
        throw new NotFoundError("Not found");
      }
      // The inbox never points at a deleted comment (#43).
      await this.notifications.entityDeleted(commentId, tx);
    });
  }
}
