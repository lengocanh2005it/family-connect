import type { TransactionContext } from "../../../shared/transaction-runner.js";
import type {
  LocationContent,
  LocationSnapshot,
  MessageType,
  PhotoContent,
  TextContent,
} from "../domain/message-content.js";

export type ConversationType = "GROUP" | "DIRECT";

export type ConversationRecord = {
  id: string;
  familyId: string;
  type: ConversationType;
  createdAt: Date;
};

export type DirectConversationRecord = ConversationRecord & {
  peerUserId: string;
};

export type MessageRecord = {
  id: string;
  conversationId: string;
  senderId: string;
  clientMessageId: string;
  type: MessageType;
  /** Set for TEXT, null otherwise. */
  body: string | null;
  /** Set for LOCATION, null otherwise. */
  location: LocationSnapshot | null;
  /** Set for PHOTO, null otherwise. Download via GET /v1/media/:id. */
  mediaId: string | null;
  createdAt: Date;
};

export type NewMessage = {
  conversationId: string;
  senderId: string;
  clientMessageId: string;
  content: TextContent | LocationContent | PhotoContent;
};

/** `created` is false when an earlier send already stored this message. */
export type StoredMessage = { message: MessageRecord; created: boolean };

/** A point in history ordered by (createdAt, id), both descending. */
export type MessagePosition = { createdAt: Date; id: string };

export abstract class ChatRepository {
  /** Returns the family group, creating it once even under concurrent calls. */
  abstract findOrCreateGroup(familyId: string): Promise<ConversationRecord>;

  abstract findConversation(id: string): Promise<ConversationRecord | null>;

  /**
   * Returns the DIRECT conversation of the pair in the family, creating it
   * once even when both users open it at the same time. Both users become
   * participants again if one had left.
   */
  abstract findOrCreateDirect(
    familyId: string,
    pairKey: string,
    userIds: [string, string]
  ): Promise<ConversationRecord>;

  /** Conversations with a live PHOTO message of this media id (#42). */
  abstract listConversationsWithMedia(mediaId: string): Promise<string[]>;

  /** Media ids among these used by any PHOTO message, deleted ones included. */
  abstract listMediaInMessages(mediaIds: string[]): Promise<string[]>;

  /** True when the user is a participant who has not left. */
  abstract isActiveParticipant(
    conversationId: string,
    userId: string
  ): Promise<boolean>;

  /** The user's DIRECT conversations in the family they have not left. */
  abstract listDirectForUser(
    familyId: string,
    userId: string
  ): Promise<DirectConversationRecord[]>;

  /** Participants of a DIRECT conversation who have not left. */
  abstract listParticipantIds(
    conversationId: string,
    transaction?: TransactionContext
  ): Promise<string[]>;

  /**
   * The group chats of `familyIds` and the user's DIRECT conversations in them
   * that the user has not left. The caller passes active families only.
   */
  abstract listForMember(
    userId: string,
    familyIds: string[]
  ): Promise<ConversationRecord[]>;

  /**
   * Stores the message unless (senderId, clientMessageId) already exists, and
   * returns the stored row either way. Concurrent duplicates store one row.
   * There is deliberately no update: a stored message, and above all its
   * location snapshot, never changes (F18, T09).
   */
  abstract insertMessageOnce(
    message: NewMessage,
    transaction?: TransactionContext
  ): Promise<StoredMessage>;

  /** Messages strictly older than `before`, newest first. */
  abstract listMessages(
    conversationId: string,
    before: MessagePosition | null,
    limit: number
  ): Promise<MessageRecord[]>;
}
