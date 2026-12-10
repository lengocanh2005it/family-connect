import type { ConversationHint, FamilyHint, ProfileHint } from "./hint.js";

/**
 * The port other modules call after a change commits (contract:
 * docs/contracts/realtime-hints.md). Hints are best-effort: these methods never
 * throw, so a lost hint cannot fail the caller's request.
 */
export abstract class HintPublisher {
  /** To the active members of `hint.familyId`. */
  abstract publishToFamily(hint: FamilyHint): Promise<void>;
  /** To the profiles that may read `hint.conversationId`. */
  abstract publishToConversation(hint: ConversationHint): Promise<void>;
  /** To the named profiles' own sockets (a location goes only to the share's recipients). */
  abstract publishToProfiles(
    profileIds: string[],
    hint: ProfileHint
  ): Promise<void>;
}
