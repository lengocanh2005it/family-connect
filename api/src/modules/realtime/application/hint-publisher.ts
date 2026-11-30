import type { ConversationHint, FamilyHint, ProfileHint } from "./hint.js";

/**
 * Port other modules call after a change is committed. Best-effort: it never throws
 * into the caller and never waits. Payloads are typed hints, so only ids leave the server.
 */
export abstract class HintPublisher {
  abstract publishToFamily(familyId: string, hint: FamilyHint): void;
  abstract publishToConversation(
    conversationId: string,
    hint: ConversationHint
  ): void;
  abstract publishToProfiles(profileIds: string[], hint: ProfileHint): void;
}

/** Port for revocation (W2-N5): call after the membership is inactive in the database. */
export abstract class FamilyRoomEviction {
  abstract evictFromFamily(profileId: string, familyId: string): void;
}
