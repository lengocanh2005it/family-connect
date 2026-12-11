import type { SyncPosition } from "../../../shared/sync-cursor.js";
import type { MessageRecord } from "./chat.repository.js";

/** A message as the sync stream sees it: removed when `deletedAt` is set. */
export type MessageChange = MessageRecord & {
  updatedAt: Date;
  deletedAt: Date | null;
};

/** Read side of the message change stream (W3-B6, docs/contracts/sync.md). */
export abstract class MessageChangesRepository {
  /**
   * Messages of the conversation changed strictly after `after`, ordered by
   * (updatedAt, id) ascending. Without `after` (a snapshot) deleted messages
   * are left out, since the client has nothing to delete yet.
   */
  abstract listChanges(
    conversationId: string,
    after: SyncPosition | null,
    limit: number
  ): Promise<MessageChange[]>;
}
