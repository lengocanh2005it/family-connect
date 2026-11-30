import type { SyncPosition } from "../../../shared/sync-cursor.js";
import type { MessageRecord } from "./chat.repository.js";

/** A message as of its last change (`id` is the message ID). */
export type MessageChange = MessageRecord &
  SyncPosition & { deletedAt: Date | null };

export abstract class MessageChangesRepository {
  /**
   * Messages of the conversation changed strictly after `after`, ordered by
   * (updatedAt, id). Without `after`, only messages not deleted (a snapshot).
   */
  abstract listMessageChanges(
    conversationId: string,
    after: SyncPosition | null,
    limit: number
  ): Promise<MessageChange[]>;
}
