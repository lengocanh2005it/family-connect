import { Module } from "@nestjs/common";
import { AuthModule } from "../auth/auth.module.js";
import { FamilyModule } from "../family/family.module.js";
import { ConnectSocketUseCase } from "./application/connect-socket.use-case.js";
import {
  ActiveFamilyMemberships,
  ConversationMemberships,
} from "./application/realtime-memberships.js";
import { FamilyModuleMemberships } from "./infrastructure/family-module-memberships.js";
import { NoConversationMemberships } from "./infrastructure/no-conversation-memberships.js";
import { HintsGateway } from "./presentation/hints.gateway.js";
import { RealtimeHubModule } from "./realtime-hub.module.js";

@Module({
  imports: [AuthModule, FamilyModule, RealtimeHubModule],
  providers: [
    HintsGateway,
    ConnectSocketUseCase,
    { provide: ActiveFamilyMemberships, useClass: FamilyModuleMemberships },
    { provide: ConversationMemberships, useClass: NoConversationMemberships },
  ],
})
export class RealtimeModule {}
