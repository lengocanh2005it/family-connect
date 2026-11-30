import { Module } from "@nestjs/common";
import { HintsGateway } from "./presentation/hints.gateway.js";

@Module({
  providers: [HintsGateway],
})
export class RealtimeModule {}
