import { Injectable } from "@nestjs/common";
import {
  DEFAULT_SYNC_LIMIT,
  SyncCursors,
  SyncPage,
} from "../../../shared/sync-cursor.js";
import {
  NotificationChange,
  NotificationChangesRepository,
} from "./notification-changes.repository.js";

/** The caller's notification changes and tombstones since a cursor (W3-B6, F21). */
@Injectable()
export class SyncNotificationsUseCase {
  constructor(
    private readonly notifications: NotificationChangesRepository,
    private readonly cursors: SyncCursors
  ) {}

  async execute(
    recipientId: string,
    query: { since?: string; limit?: number }
  ): Promise<SyncPage<NotificationChange>> {
    // The stream is bound to the caller, so another user's cursor fails here.
    const stream = `notifications:${recipientId}`;
    const after = await this.cursors.decode(stream, query.since);
    const limit = query.limit ?? DEFAULT_SYNC_LIMIT;
    const rows = await this.notifications.listChanges(
      recipientId,
      after,
      limit + 1
    );
    return this.cursors.page(stream, after, rows, limit);
  }
}
