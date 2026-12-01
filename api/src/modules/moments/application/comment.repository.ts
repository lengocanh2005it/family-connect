import type { TransactionContext } from "../../../shared/transaction-runner.js";
import type { FeedPosition } from "../domain/feed-cursor.js";

export type CommentRecord = {
  id: string;
  momentId: string;
  authorId: string;
  requestId: string;
  body: string;
  createdAt: Date;
  updatedAt: Date;
  deletedAt: Date | null;
};

/** createdAt comes from the app clock so the page cursor matches it exactly. */
export type NewComment = Omit<CommentRecord, "updatedAt" | "deletedAt">;

export abstract class CommentRepository {
  /**
   * Inserts unless the author already used this requestId; then nothing is
   * written and the stored comment (deleted or not) comes back with
   * created = false. Concurrent duplicates are safe.
   */
  abstract insertOnce(
    comment: NewComment,
    transaction?: TransactionContext
  ): Promise<{ comment: CommentRecord; created: boolean }>;

  /**
   * Live comments of a live moment, oldest first by (createdAt, id), strictly
   * after `after`. Empty when `userId` is not an active member of its family.
   */
  abstract listForMoment(
    momentId: string,
    userId: string,
    after: FeedPosition | null,
    limit: number
  ): Promise<CommentRecord[]>;

  /** A live comment on a live moment that `userId` may see, or null. */
  abstract findForActiveMember(
    commentId: string,
    momentId: string,
    userId: string
  ): Promise<CommentRecord | null>;

  /** Changes the body of a live comment; null when it is gone. */
  abstract updateBody(
    commentId: string,
    body: string,
    at: Date
  ): Promise<CommentRecord | null>;

  /** Soft-deletes a live comment; false when it was already gone. */
  abstract softDelete(
    commentId: string,
    at: Date,
    transaction?: TransactionContext
  ): Promise<boolean>;
}
