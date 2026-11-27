import { Module } from "@nestjs/common";
import { AuthModule } from "../auth/auth.module.js";
import { HintsGateway } from "./presentation/hints.gateway.js";
import { WsAuthenticator } from "./presentation/ws-authenticator.js";

@Module({
  imports: [AuthModule],
  providers: [HintsGateway, WsAuthenticator],
})
export class RealtimeModule {}
