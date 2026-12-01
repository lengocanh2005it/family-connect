import type { SyncPosition } from "../../../shared/sync-cursor.js";
import type { FamilyRole } from "./family-management.repository.js";

/** A membership as of its last change. `id` is the member's Profile ID. */
export type MemberChange = SyncPosition & {
  displayName: string;
  role: FamilyRole;
  /** Set when the membership is no longer active (left, kicked). */
  deletedAt: Date | null;
};

export abstract class MemberChangesRepository {
  /**
   * Memberships of the family changed strictly after `after`, ordered by
   * (updatedAt, id). Without `after`, only active memberships (a snapshot).
   */
  abstract listMemberChanges(
    familyId: string,
    after: SyncPosition | null,
    limit: number
  ): Promise<MemberChange[]>;
}
