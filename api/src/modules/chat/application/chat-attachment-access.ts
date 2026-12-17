import { Injectable } from "@nestjs/common";
import { NotFoundError } from "../../../shared/domain-error.js";
import {
  AttachmentAccessChecker,
  AttachmentDecision,
} from "../../moments/application/attachment-access.js";
import { ChatRepository } from "./chat.repository.js";
import { ConversationAccessPolicy } from "./chat.use-cases.js";

/**
 * #42: a photo sent in chat is readable by the readers of its conversation.
 * Group chat: an active family member. DM: one of its participants who has
 * not left. Anyone else gets the outsider not-found.
 */
@Injectable()
export class ChatAttachmentAccess extends AttachmentAccessChecker {
  constructor(
    private readonly chat: ChatRepository,
    private readonly access: ConversationAccessPolicy
  ) {
    super();
  }

  async check(callerId: string, mediaId: string): Promise<AttachmentDecision> {
    const conversations = await this.chat.listConversationsWithMedia(mediaId);
    if (conversations.length === 0) return "NOT_ATTACHED";
    for (const conversation of conversations) {
      try {
        await this.access.requireMember(callerId, conversation.id);
        return "ALLOWED";
      } catch (error) {
        if (!(error instanceof NotFoundError)) throw error;
      }
    }
    return "DENIED";
  }
}
