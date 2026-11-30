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

/** Port for sign-out: closes the open sockets of an Auth Session after it has ended. */
export abstract class SessionDisconnector {
  abstract disconnectSession(sessionId: string): void;
}

/** Port for revocation (W2-N5): call after the membership is inactive in the database. */
export abstract class FamilyRoomEviction {
  abstract evictFromFamily(profileId: string, familyId: string): void;
}

/**
 * Port for chat: call when a conversation is created or reopened, so sockets that
 * connected earlier hear it without reconnecting. Only sockets already in the
 * family room join, so an evicted or outside profile never does.
 */
export abstract class ConversationRooms {
  /** Omit `profileIds` for the group chat (every active member of the family). */
  abstract joinConversation(
    conversationId: string,
    familyId: string,
    profileIds?: readonly string[]
  ): void;
}
