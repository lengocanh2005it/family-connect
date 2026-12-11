import { Injectable } from "@nestjs/common";
import { SyncCursors, type SyncPage } from "../../../shared/sync-cursor.js";
import {
  NotificationChange,
  NotificationChangesRepository,
} from "./notification-changes.repository.js";

/**
 * GET /notifications/changes (W3-B6). The stream is the caller's own inbox,
 * named by the id from the token, so another user's cursor is rejected and
 * no query can leave the caller's rows.
 */
@Injectable()
export class SyncNotificationsUseCase {
  constructor(
    private readonly changes: NotificationChangesRepository,
    private readonly cursors: SyncCursors
  ) {}

  execute(
    recipientId: string,
    query: { since?: string; limit?: number }
  ): Promise<SyncPage<NotificationChange>> {
    return this.cursors.read(
      `notifications:${recipientId}`,
      query,
      (after, take) => this.changes.listChanges(recipientId, after, take)
    );
  }
}
