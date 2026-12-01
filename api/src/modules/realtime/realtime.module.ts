import { Module } from "@nestjs/common";
import { AuthModule } from "../auth/auth.module.js";
import { ChatModule } from "../chat/chat.module.js";
import { FamilyModule } from "../family/family.module.js";
import { ConnectSocketUseCase } from "./application/connect-socket.use-case.js";
import {
  ActiveFamilyMemberships,
  ConversationMemberships,
} from "./application/realtime-memberships.js";
import { FamilyModuleMemberships } from "./infrastructure/family-module-memberships.js";
import { ChatModuleConversationMemberships } from "./infrastructure/chat-module-conversation-memberships.js";
import { HintsGateway } from "./presentation/hints.gateway.js";
import { RealtimeHubModule } from "./realtime-hub.module.js";

@Module({
  imports: [AuthModule, ChatModule, FamilyModule, RealtimeHubModule],
  providers: [
    HintsGateway,
    ConnectSocketUseCase,
    { provide: ActiveFamilyMemberships, useClass: FamilyModuleMemberships },
    {
      provide: ConversationMemberships,
      useClass: ChatModuleConversationMemberships,
    },
  ],
})
export class RealtimeModule {}
