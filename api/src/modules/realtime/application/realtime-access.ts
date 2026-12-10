/**
 * The membership answers the realtime module needs, read fresh from the family
 * and chat modules on every call. Rooms are never trusted on their own: each hint
 * re-checks its recipients, so a membership that ends stops delivery at once.
 */
export abstract class RealtimeAccess {
  /** Families where the profile has an active membership. */
  abstract listFamilyIds(profileId: string): Promise<string[]>;
  abstract canReadFamily(profileId: string, familyId: string): Promise<boolean>;
  /** True only when the profile may read it and it belongs to that family. */
  abstract canReadConversation(
    profileId: string,
    conversationId: string,
    familyId: string
  ): Promise<boolean>;
}
