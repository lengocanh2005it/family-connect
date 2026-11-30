import { Module } from "@nestjs/common";
import { PrismaModule } from "../../infrastructure/prisma/prisma.module.js";
import { AuthModule } from "../auth/auth.module.js";
import { FamilyModule } from "../family/family.module.js";
import { NotificationsModule } from "../notifications/notifications.module.js";
import { ChatRepository } from "./application/chat.repository.js";
import {
  ConversationAccessPolicy,
  GetGroupConversationUseCase,
  ListMemberConversationsUseCase,
  ListMessagesUseCase,
  SendMessageUseCase,
} from "./application/chat.use-cases.js";
import {
  ListDirectConversationsUseCase,
  OpenDirectConversationUseCase,
} from "./application/direct-conversation.use-cases.js";
import { MessageChangesRepository } from "./application/message-changes.repository.js";
import { SyncMessagesUseCase } from "./application/sync-messages.use-case.js";
import { PrismaChatRepository } from "./infrastructure/prisma-chat.repository.js";
import { ChatController } from "./presentation/chat.controller.js";

/**
 * Chat composition root (F16). Membership comes from FamilyModule's
 * FamilyAccessPolicy; chat never reads family tables itself.
 */
@Module({
  imports: [AuthModule, FamilyModule, NotificationsModule, PrismaModule],
  controllers: [ChatController],
  providers: [
    ConversationAccessPolicy,
    GetGroupConversationUseCase,
    SendMessageUseCase,
    ListMessagesUseCase,
    OpenDirectConversationUseCase,
    ListDirectConversationsUseCase,
    ListMemberConversationsUseCase,
    SyncMessagesUseCase,
    { provide: ChatRepository, useClass: PrismaChatRepository },
    { provide: MessageChangesRepository, useExisting: ChatRepository },
  ],
  exports: [ListMemberConversationsUseCase],
})
export class ChatModule {}
