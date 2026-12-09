import { Module } from "@nestjs/common";
import { RealtimeEvictionPort } from "./application/realtime-eviction.port.js";
import { HintsGateway } from "./presentation/hints.gateway.js";

@Module({
  providers: [
    HintsGateway,
    { provide: RealtimeEvictionPort, useExisting: HintsGateway },
  ],
  exports: [RealtimeEvictionPort],
})
export class RealtimeModule {}
