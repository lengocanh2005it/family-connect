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
  type: "TEXT";
  body: string | null;
  createdAt: Date;
};

export type NewTextMessage = {
  conversationId: string;
  senderId: string;
  clientMessageId: string;
  body: string;
};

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

  /**
   * Stores the message unless (senderId, clientMessageId) already exists, and
   * returns the stored row either way. Concurrent duplicates store one row.
   */
  abstract insertMessageOnce(message: NewTextMessage): Promise<MessageRecord>;

  /** Messages strictly older than `before`, newest first. */
  abstract listMessages(
    conversationId: string,
    before: MessagePosition | null,
    limit: number
  ): Promise<MessageRecord[]>;
}
