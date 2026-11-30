import type { SyncPosition } from "../../../shared/sync-cursor.js";
import type { InboxItem } from "./notification-inbox.repository.js";

/**
 * A notification as of its last change. `deletedAt` is set when the row is
 * gone for the recipient: its target was deleted, or the recipient is no
 * longer an active member of its family.
 */
export type NotificationChange = InboxItem &
  SyncPosition & { deletedAt: Date | null };

export abstract class NotificationChangesRepository {
  /**
   * The recipient's notifications changed strictly after `after`, ordered by
   * (updatedAt, id). Without `after`, only the rows the inbox shows (a snapshot).
   */
  abstract listChanges(
    recipientId: string,
    after: SyncPosition | null,
    limit: number
  ): Promise<NotificationChange[]>;
}
