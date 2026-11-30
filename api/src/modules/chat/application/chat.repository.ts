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
