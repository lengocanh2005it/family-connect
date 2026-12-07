import { forwardRef, Module } from "@nestjs/common";
import { PrismaModule } from "../../infrastructure/prisma/prisma.module.js";
import { AuthModule } from "../auth/auth.module.js";
import { FamilyModule } from "../family/family.module.js";
import { ChatRepository } from "./application/chat.repository.js";
import {
  ConversationAccessPolicy,
  GetGroupConversationUseCase,
  ListMessagesUseCase,
  SendMessageUseCase,
} from "./application/chat.use-cases.js";
import { OpenDirectConversationUseCase } from "./application/direct-conversation.use-cases.js";
import { PrismaChatRepository } from "./infrastructure/prisma-chat.repository.js";
import { ChatController } from "./presentation/chat.controller.js";

/**
 * Chat composition root (F16). Membership comes from FamilyModule's
 * FamilyAccessPolicy; repository mutations recheck it under lifecycle locks.
 */
@Module({
  imports: [AuthModule, forwardRef(() => FamilyModule), PrismaModule],
  controllers: [ChatController],
  providers: [
    ConversationAccessPolicy,
    GetGroupConversationUseCase,
    SendMessageUseCase,
    ListMessagesUseCase,
    OpenDirectConversationUseCase,
    { provide: ChatRepository, useClass: PrismaChatRepository },
  ],
  exports: [ChatRepository, ConversationAccessPolicy],
})
export class ChatModule {}
