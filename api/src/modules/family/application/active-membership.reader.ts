/**
 * When a Profile's current active membership of a Family began: the time it
 * joined, or last rejoined. Sync uses it so nobody is told what was deleted
 * before they were a member (W3-B6, docs/contracts/sync.md).
 */
export abstract class ActiveMembershipReader {
  /** Null when the Profile is not an active member of the Family. */
  abstract activeSince(
    familyId: string,
    profileId: string
  ): Promise<Date | null>;
}
