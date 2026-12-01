import { Injectable } from "@nestjs/common";
import { NotFoundError } from "../../../shared/domain-error.js";
import {
  AttachmentAccess,
  type AttachmentVerdict,
} from "../../media/application/attachment-access.js";
import { ChatRepository } from "./chat.repository.js";
import { ConversationAccessPolicy } from "./chat.use-cases.js";

/**
 * Who may download a photo sent in chat (#42): exactly who may read one of
 * the conversations it was sent in. Group chat: an active family member. DM:
 * one of its participants who has not left. Registered with the media
 * module's AttachmentAccessRegistry in ChatModule.
 */
@Injectable()
export class ChatAttachmentAccess extends AttachmentAccess {
  constructor(
    private readonly chat: ChatRepository,
    private readonly access: ConversationAccessPolicy
  ) {
    super();
  }

  async canRead(mediaId: string, userId: string): Promise<AttachmentVerdict> {
    const conversations = await this.chat.listConversationsWithMedia(mediaId);
    if (conversations.length === 0) return "NOT_ATTACHED";
    for (const conversationId of conversations) {
      try {
        await this.access.requireMember(userId, conversationId);
        return "ALLOWED";
      } catch (error) {
        if (!(error instanceof NotFoundError)) throw error;
      }
    }
    return "DENIED";
  }

  // A photo of a deleted message stays attached: deleting it is a separate
  // product decision, not orphan cleanup.
  attachedAmong(mediaIds: string[]): Promise<string[]> {
    return this.chat.listMediaInMessages(mediaIds);
  }
}
