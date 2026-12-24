import type { SyncPosition } from "../../../shared/sync-cursor.js";
import type { FamilyRole } from "./family-management.repository.js";

/**
 * A membership as the sync stream sees it. `id` is the member's profile ID;
 * `deletedAt` is set once the member left or was removed (INACTIVE).
 */
export type MemberChange = {
  id: string;
  displayName: string;
  avatarVersion: string | null;
  role: FamilyRole;
  updatedAt: Date;
  deletedAt: Date | null;
};

/** Read side of the member change stream (W3-B6, docs/contracts/sync.md). */
export abstract class MemberChangesRepository {
  /**
   * Memberships of the family changed strictly after `after`, ordered by
   * (updatedAt, profile ID) ascending. Without `after` (a snapshot) inactive
   * members are left out, since the client has nothing to delete yet.
   * `memberSince` is when the caller's membership began: older removals are
   * left out too, whatever the (unsigned) cursor says.
   */
  abstract listChanges(
    familyId: string,
    after: SyncPosition | null,
    limit: number,
    memberSince: Date
  ): Promise<MemberChange[]>;
}
