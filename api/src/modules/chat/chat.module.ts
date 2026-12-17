import { forwardRef, Module } from "@nestjs/common";
import { PrismaModule } from "../../infrastructure/prisma/prisma.module.js";
import { AuthModule } from "../auth/auth.module.js";
import { FamilyModule } from "../family/family.module.js";
import { NotificationsModule } from "../notifications/notifications.module.js";
import { RealtimeModule } from "../realtime/realtime.module.js";
import { ChatRepository } from "./application/chat.repository.js";
import { ChatAttachmentAccess } from "./application/chat-attachment-access.js";
import { MediaAccess } from "./application/media-access.port.js";
import { AttachmentAccessRegistry } from "../moments/application/attachment-access.js";
import {
  ConversationAccessPolicy,
  GetGroupConversationUseCase,
  ListMessagesUseCase,
  MarkConversationReadUseCase,
  SendMessageUseCase,
} from "./application/chat.use-cases.js";
import { OpenDirectConversationUseCase } from "./application/direct-conversation.use-cases.js";
import { MessageChangesRepository } from "./application/message-changes.repository.js";
import { SyncMessagesUseCase } from "./application/sync-messages.use-case.js";
import { PrismaChatRepository } from "./infrastructure/prisma-chat.repository.js";
import { PrismaMessageChangesRepository } from "./infrastructure/prisma-message-changes.repository.js";
import { MediaModuleAccess } from "./infrastructure/media-module-access.js";
import { MomentsModule } from "../moments/moments.module.js";
import { ChatController } from "./presentation/chat.controller.js";
import { MessageChangesController } from "./presentation/message-changes.controller.js";

/**
 * Chat composition root (F16). Membership comes from FamilyModule's
 * FamilyAccessPolicy; repository mutations recheck it under lifecycle locks.
 */
@Module({
  imports: [
    AuthModule,
    forwardRef(() => FamilyModule),
    NotificationsModule,
    // RealtimeModule checks conversation access through this module.
    forwardRef(() => RealtimeModule),
    // Chat registers ChatAttachmentAccess so media can ask it who may read a chat photo.
    forwardRef(() => MomentsModule),
    PrismaModule,
  ],
  controllers: [ChatController, MessageChangesController],
  providers: [
    ConversationAccessPolicy,
    GetGroupConversationUseCase,
    SendMessageUseCase,
    ListMessagesUseCase,
    MarkConversationReadUseCase,
    OpenDirectConversationUseCase,
    SyncMessagesUseCase,
    ChatAttachmentAccess,
    { provide: MediaAccess, useClass: MediaModuleAccess },
    { provide: ChatRepository, useClass: PrismaChatRepository },
    {
      provide: MessageChangesRepository,
      useClass: PrismaMessageChangesRepository,
    },
  ],
  exports: [ChatRepository, ConversationAccessPolicy],
})
export class ChatModule {
  constructor(
    attachments: AttachmentAccessRegistry,
    chatAccess: ChatAttachmentAccess
  ) {
    attachments.register(chatAccess);
  }
}
