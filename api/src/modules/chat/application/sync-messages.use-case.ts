import { Injectable } from "@nestjs/common";
import { NotFoundError } from "../../../shared/domain-error.js";
import { ActiveMembershipReader } from "../../family/application/active-membership.reader.js";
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
    private readonly memberships: ActiveMembershipReader,
    private readonly changes: MessageChangesRepository,
    private readonly cursors: SyncCursors
  ) {}

  async execute(
    callerId: string,
    conversationId: string,
    query: { since?: string; limit?: number }
  ): Promise<SyncPage<MessageChange>> {
    // Scope to the stored id, not the path id (see SendMessageUseCase).
    const { id, familyId } = await this.access.requireMember(
      callerId,
      conversationId
    );
    const memberSince = await this.memberships.activeSince(familyId, callerId);
    if (memberSince === null) throw new NotFoundError("Not found");
    return this.cursors.read(`messages:${id}`, query, (after, take) =>
      this.changes.listChanges(id, after, take, memberSince)
    );
  }
}
