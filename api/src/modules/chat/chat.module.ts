import { Module, OnModuleInit } from "@nestjs/common";
import { AttachmentAccessRegistry } from "../media/application/attachment-access.js";
import { MembershipRevocationRegistry } from "../family/application/membership-revocation.js";
import { ChatAttachmentAccess } from "./application/chat-attachment-access.js";
import { PrismaModule } from "../../infrastructure/prisma/prisma.module.js";
import { AuthModule } from "../auth/auth.module.js";
import { FamilyModule } from "../family/family.module.js";
import { MediaModule } from "../media/media.module.js";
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
import { MediaAccess } from "./application/media-access.port.js";
import { MessageChangesRepository } from "./application/message-changes.repository.js";
import { SyncMessagesUseCase } from "./application/sync-messages.use-case.js";
import { PrismaChatRepository } from "./infrastructure/prisma-chat.repository.js";
import { ChatMembershipRevocation } from "./infrastructure/chat-membership-revocation.js";
import { MediaModuleAccess } from "./infrastructure/media-module-access.js";
import { ChatController } from "./presentation/chat.controller.js";

/**
 * Chat composition root (F16). Membership comes from FamilyModule's
 * FamilyAccessPolicy; chat never reads family tables itself.
 */
@Module({
  imports: [
    AuthModule,
    FamilyModule,
    MediaModule,
    NotificationsModule,
    PrismaModule,
  ],
  controllers: [ChatController],
  providers: [
    ConversationAccessPolicy,
    ChatAttachmentAccess,
    GetGroupConversationUseCase,
    SendMessageUseCase,
    ListMessagesUseCase,
    OpenDirectConversationUseCase,
    ListDirectConversationsUseCase,
    ListMemberConversationsUseCase,
    SyncMessagesUseCase,
    ChatMembershipRevocation,
    { provide: ChatRepository, useClass: PrismaChatRepository },
    { provide: MediaAccess, useClass: MediaModuleAccess },
    { provide: MessageChangesRepository, useExisting: ChatRepository },
  ],
  exports: [ListMemberConversationsUseCase],
})
export class ChatModule implements OnModuleInit {
  constructor(
    private readonly attachmentRegistry: AttachmentAccessRegistry,
    private readonly chatAttachments: ChatAttachmentAccess,
    private readonly revocations: MembershipRevocationRegistry,
    private readonly chatRevocation: ChatMembershipRevocation
  ) {}

  // Media downloads of chat photos follow conversation membership (#42).
  onModuleInit(): void {
    this.attachmentRegistry.register(this.chatAttachments);
    // Leaving or removal sets left_at in the same transaction (W2-N5).
    this.revocations.register(this.chatRevocation);
  }
}
