import { forwardRef, Module } from "@nestjs/common";
import { AuthModule } from "../auth/auth.module.js";
import { ChatModule } from "../chat/chat.module.js";
import { FamilyModule } from "../family/family.module.js";
import { HintPublisher } from "./application/hint-publisher.js";
import { RealtimeAccess } from "./application/realtime-access.js";
import { RealtimeEvictionPort } from "./application/realtime-eviction.port.js";
import { RealtimeHub } from "./application/realtime-hub.js";
import { ModuleRealtimeAccess } from "./infrastructure/module-realtime-access.js";
import { HintsGateway } from "./presentation/hints.gateway.js";

@Module({
  imports: [
    AuthModule,
    forwardRef(() => FamilyModule),
    forwardRef(() => ChatModule),
  ],
  providers: [
    RealtimeHub,
    ModuleRealtimeAccess,
    HintsGateway,
    { provide: RealtimeAccess, useExisting: ModuleRealtimeAccess },
    { provide: HintPublisher, useExisting: RealtimeHub },
    { provide: RealtimeEvictionPort, useExisting: RealtimeHub },
  ],
  exports: [HintPublisher, RealtimeEvictionPort],
})
export class RealtimeModule {}
