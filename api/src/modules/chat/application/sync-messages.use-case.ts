import { Injectable } from "@nestjs/common";
import {
  DEFAULT_SYNC_LIMIT,
  SyncCursors,
  SyncPage,
} from "../../../shared/sync-cursor.js";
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
    private readonly cursors: SyncCursors
  ) {}

  async execute(
    callerId: string,
    conversationId: string,
    query: { since?: string; limit?: number }
  ): Promise<SyncPage<MessageChange>> {
    // Access first: an outsider gets 404 whatever cursor it sends.
    await this.access.requireMember(callerId, conversationId);
    const stream = `messages:${conversationId}`;
    const after = this.cursors.decode(stream, query.since);
    const limit = query.limit ?? DEFAULT_SYNC_LIMIT;
    const rows = await this.messages.listMessageChanges(
      conversationId,
      after,
      limit + 1
    );
    return this.cursors.page(stream, after, rows, limit);
  }
}
