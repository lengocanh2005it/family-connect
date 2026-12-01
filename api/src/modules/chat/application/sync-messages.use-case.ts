import { Injectable } from "@nestjs/common";
import {
  DEFAULT_SYNC_LIMIT,
  SyncCursors,
  SyncPage,
} from "../../../shared/sync-cursor.js";
import { NotificationPort } from "../../notifications/application/notification.port.js";
import { ConversationAccessPolicy } from "./chat.use-cases.js";
import {
  MessageChange,
  MessageChangesRepository,
} from "./message-changes.repository.js";

/** Message changes and tombstones since a cursor (W3-B6, F21). */
@Injectable()
export class SyncMessagesUseCase {
  constructor(
    private readonly messages: MessageChangesRepository,
    private readonly access: ConversationAccessPolicy,
    private readonly cursors: SyncCursors,
    private readonly notifications: NotificationPort
  ) {}

  async execute(
    callerId: string,
    conversationId: string,
    query: { since?: string; limit?: number }
  ): Promise<SyncPage<MessageChange>> {
    // Access first: an outsider gets 404 whatever cursor it sends.
    await this.access.requireMember(callerId, conversationId);
    const stream = `messages:${conversationId}`;
    const after = await this.cursors.decode(stream, query.since);
    const limit = query.limit ?? DEFAULT_SYNC_LIMIT;
    const rows = await this.messages.listMessageChanges(
      conversationId,
      after,
      limit + 1
    );
    // An open chat catches up here, so reading the stream is reading the
    // chat: its inbox rows become read (a no-op when none are unread).
    // Marked after the read, so a message this page returned never stays unread.
    await this.notifications.conversationOpened(callerId, conversationId);
    return this.cursors.page(stream, after, rows, limit);
  }
}
