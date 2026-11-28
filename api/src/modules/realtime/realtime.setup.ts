import { INestApplication } from "@nestjs/common";
import { AccessTokenVerifier } from "../auth/application/access-token.js";
import { JwtWsAdapter } from "./presentation/jwt-ws.adapter.js";

/** Installs the JWT-checking WebSocket adapter. Call before `app.listen()`. */
export function useRealtimeAdapter(app: INestApplication) {
  app.useWebSocketAdapter(new JwtWsAdapter(app, app.get(AccessTokenVerifier)));
}
