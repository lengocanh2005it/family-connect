import type { SyncPosition } from "../../../shared/sync-cursor.js";
import type { InboxRow } from "./notification.repository.js";

/**
 * An inbox row as the sync stream sees it. `deletedAt` is set once the inbox
 * no longer lists the row: its target was deleted, or the recipient is not an
 * active member of its family.
 */
export type NotificationChange = InboxRow & {
  updatedAt: Date;
  deletedAt: Date | null;
};

/** Read side of the notification change stream (W3-B6, docs/contracts/sync.md). */
export abstract class NotificationChangesRepository {
  /**
   * The recipient's own rows changed strictly after `after`, ordered by
   * (updatedAt, id) ascending. Without `after` (a snapshot) only the rows the
   * inbox lists, since the client has nothing to delete yet.
   */
  abstract listChanges(
    recipientId: string,
    after: SyncPosition | null,
    limit: number
  ): Promise<NotificationChange[]>;
}
