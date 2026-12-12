import type { SyncPosition } from "../../../shared/sync-cursor.js";
import type { MomentRecord } from "./moment.repository.js";

/** Read side of the moment change stream (W3-B6, docs/contracts/sync.md). */
export abstract class MomentChangesRepository {
  /**
   * Moments of the family changed strictly after `after`, ordered by
   * (updatedAt, id) ascending; a deleted one has `deletedAt` set. Without
   * `after` (a snapshot) deleted moments are left out, since the client has
   * nothing to delete yet.
   * `memberSince` is when the caller's membership began: older deletions are
   * left out too, whatever the (unsigned) cursor says.
   * `viewerId` is the caller, whose own reaction fills `myReaction`.
   */
  abstract listChanges(
    familyId: string,
    after: SyncPosition | null,
    limit: number,
    memberSince: Date,
    viewerId: string
  ): Promise<MomentRecord[]>;
}
