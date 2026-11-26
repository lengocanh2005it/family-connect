import { Logger, Module } from "@nestjs/common";
import { JwtModule } from "@nestjs/jwt";
import { HintsGateway } from "./presentation/hints.gateway.js";
import { WsAuthenticator } from "./presentation/ws-authenticator.js";

@Module({
  imports: [
    // Spike only: verification moves behind the auth module's port once W1-N4 lands.
    JwtModule.registerAsync({
      useFactory: () => {
        const secret = process.env.JWT_SECRET;
        // No secret: every handshake fails verification and is refused (fail closed).
        if (!secret)
          new Logger("RealtimeModule").warn(
            "JWT_SECRET is not set; all WebSocket connections will be refused"
          );
        return { secret };
      },
    }),
  ],
  providers: [HintsGateway, WsAuthenticator],
})
export class RealtimeModule {}
