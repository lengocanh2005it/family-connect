import { Injectable } from "@nestjs/common";
import { SyncCursors, type SyncPage } from "../../../shared/sync-cursor.js";
import { ConversationAccessPolicy } from "./chat.use-cases.js";
import {
  MessageChange,
  MessageChangesRepository,
} from "./message-changes.repository.js";

/**
 * GET /conversations/:id/messages/changes (W3-B6). Access goes through the
 * same ConversationAccessPolicy as history, so sync never shows more than the
 * caller may read, and it is checked before the cursor is decoded.
 */
@Injectable()
export class SyncMessagesUseCase {
  constructor(
    private readonly access: ConversationAccessPolicy,
    private readonly changes: MessageChangesRepository,
    private readonly cursors: SyncCursors
  ) {}

  async execute(
    callerId: string,
    conversationId: string,
    query: { since?: string; limit?: number }
  ): Promise<SyncPage<MessageChange>> {
    // Scope to the stored id, not the path id (see SendMessageUseCase).
    const { id } = await this.access.requireMember(callerId, conversationId);
    return this.cursors.read(`messages:${id}`, query, (after, take) =>
      this.changes.listChanges(id, after, take)
    );
  }
}
