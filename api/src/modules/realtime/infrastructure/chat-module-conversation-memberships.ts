import { Injectable } from "@nestjs/common";
import { ListMemberConversationsUseCase } from "../../chat/application/chat.use-cases.js";
import { ConversationMemberships } from "../application/realtime-memberships.js";

/**
 * Reads conversations through the chat module's application port: the group
 * chat of every active family plus the direct conversations not left (#28).
 */
@Injectable()
export class ChatModuleConversationMemberships extends ConversationMemberships {
  constructor(private readonly conversations: ListMemberConversationsUseCase) {
    super();
  }

  listActiveConversations(profileId: string) {
    return this.conversations.execute(profileId);
  }
}
