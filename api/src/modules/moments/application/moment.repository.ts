import { ConflictError } from "../../../shared/domain-error.js";
import type { MomentPlace } from "../domain/moment-rules.js";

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
};

/**
 * createdAt comes from the app clock (millisecond precision), so a feed
 * cursor built from it matches the stored value exactly.
 */
export type NewMoment = Omit<MomentRecord, "updatedAt" | "deletedAt">;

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
}
