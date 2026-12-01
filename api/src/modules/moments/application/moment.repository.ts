import type { TransactionContext } from "../../../shared/transaction-runner.js";
import { ConflictError } from "../../../shared/domain-error.js";
import type { FeedPosition } from "../domain/feed-cursor.js";
import type { MomentPlace } from "../domain/moment-rules.js";
import type { MomentReaction } from "../domain/reaction.js";

export type MomentRecord = {
  id: string;
  familyId: string;
  authorId: string;
  requestId: string;
  caption: string | null;
  place: MomentPlace | null;
  /** Photo ids in display order. */
  mediaIds: string[];
  momentAt: Date;
  createdAt: Date;
  updatedAt: Date;
  deletedAt: Date | null;
  /** Every member's reaction; a family is small, so all of them are loaded. */
  reactions: MomentReaction[];
};

/**
 * createdAt comes from the app clock (millisecond precision), so a feed
 * cursor built from it matches the stored value exactly.
 */
export type NewMoment = Omit<
  MomentRecord,
  "updatedAt" | "deletedAt" | "reactions"
>;

/** Fields the author may edit; undefined keeps the current value. */
export type MomentChanges = {
  caption?: string | null;
  place?: MomentPlace | null;
  momentAt?: Date;
};

/** Thrown by the repository when a photo already belongs to another moment. */
export class MediaAlreadyAttachedError extends ConflictError {
  override readonly code = "MEDIA_ALREADY_ATTACHED";

  constructor() {
    super("A photo already belongs to another moment");
  }
}

export abstract class MomentRepository {
  /**
   * Inserts the moment and its photo links unless the author already used
   * this requestId; then nothing is written and the stored moment (deleted or
   * not) comes back with created = false. Concurrent duplicates are safe.
   * Throws MediaAlreadyAttachedError when a photo is linked elsewhere.
   */
  abstract insertOnce(
    moment: NewMoment
  ): Promise<{ moment: MomentRecord; created: boolean }>;

  /** The moment a photo is attached to, or null when it is attached to none. */
  abstract findByMedia(
    mediaId: string
  ): Promise<{ familyId: string; deleted: boolean } | null>;

  /** A live (not deleted) moment, only when `userId` is an active member of its family. */
  abstract findForActiveMember(
    momentId: string,
    userId: string
  ): Promise<MomentRecord | null>;

  /**
   * Live moments of a family, newest first by (createdAt, id), strictly after
   * `before`. Empty when `userId` is not an active member.
   */
  abstract listFeed(
    familyId: string,
    userId: string,
    before: FeedPosition | null,
    limit: number
  ): Promise<MomentRecord[]>;

  /** Applies the changes to a live moment; null when it is gone. */
  abstract update(
    momentId: string,
    changes: MomentChanges,
    at: Date
  ): Promise<MomentRecord | null>;

  /** Soft-deletes a live moment; false when it was already gone. */
  abstract softDelete(
    momentId: string,
    at: Date,
    transaction?: TransactionContext
  ): Promise<boolean>;
}
