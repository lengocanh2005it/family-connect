import type { TransactionContext } from "../../../shared/transaction-runner.js";
import type {
  LocationSnapshot,
  MessageContent,
  MessageType,
} from "../domain/message-content.js";

// Re-exported so the presentation layer, which may not reach into domain/,
// can name what a message carries.
export type { LocationSnapshot, MessageContent, MessageType };

export type ConversationType = "GROUP" | "DIRECT";

export type ConversationRecord = {
  id: string;
  familyId: string;
  type: ConversationType;
  createdAt: Date;
};

export type MessageRecord = {
  id: string;
  conversationId: string;
  senderId: string;
  clientMessageId: string;
  type: MessageType;
  /** Text of a TEXT or HELP message; null for other types. */
  body: string | null;
  /** Media id of a PHOTO message; null otherwise. */
  mediaId: string | null;
  /** Snapshot of a LOCATION message, or of a HELP message sent with one; null otherwise. */
  location: LocationSnapshot | null;
  createdAt: Date;
};

export type NewMessage = {
  conversationId: string;
  senderId: string;
  clientMessageId: string;
  content: MessageContent;
};

/** `created` is false when the row already existed (an idempotent retry). */
export type StoredMessage = { message: MessageRecord; created: boolean };

/** A point in history ordered by (createdAt, id), both descending. */
export type MessagePosition = { createdAt: Date; id: string };

export abstract class ChatRepository {
  /** Returns the family group, creating it once even under concurrent calls. */
  abstract findOrCreateGroup(
    familyId: string,
    profileId: string
  ): Promise<ConversationRecord>;

  /**
   * Returns the open DIRECT thread for the pair, creating one when none is open.
   * Both Profiles must be ACTIVE members of the Family or the call throws the
   * protected not-found. A thread archived with left_at (membership revoked,
   * #30) is never reopened: a later thread for the same pair gets a fresh key.
   */
  abstract findOrCreateDirect(
    familyId: string,
    userA: string,
    userB: string
  ): Promise<ConversationRecord>;

  /** Stamps left_at on the Profile's conversation memberships in the Family (#30). */
  abstract markLeftForFamily(
    tx: TransactionContext,
    familyId: string,
    userId: string,
    leftAt: Date
  ): Promise<void>;

  /** Restores only the GROUP participant after an inactive member rejoins. */
  abstract restoreGroupMembership(
    tx: TransactionContext,
    familyId: string,
    profileId: string
  ): Promise<void>;

  abstract findConversation(id: string): Promise<ConversationRecord | null>;

  /** True when the user is a conversation member who has not left. */
  abstract isActiveConversationMember(
    conversationId: string,
    userId: string
  ): Promise<boolean>;

  /** True when a member of the conversation has left it (an archived DM). */
  abstract hasDepartedMember(conversationId: string): Promise<boolean>;

  /** Members of the conversation who have not left. */
  abstract activeMemberIds(conversationId: string): Promise<string[]>;

  /** Conversations whose messages reference this media object. */
  abstract listConversationsWithMedia(
    mediaId: string
  ): Promise<ConversationRecord[]>;

  /**
   * Stores the message unless (senderId, clientMessageId) already exists, and
   * returns the stored row either way. Concurrent duplicates store one row,
   * and only the call that stored it gets `created: true`.
   */
  abstract insertMessageOnce(message: NewMessage): Promise<StoredMessage>;

  /** Messages strictly older than `before`, newest first. */
  abstract listMessages(
    conversationId: string,
    before: MessagePosition | null,
    limit: number
  ): Promise<MessageRecord[]>;
}
