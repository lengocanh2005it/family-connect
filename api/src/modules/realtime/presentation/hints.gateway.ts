import { Logger } from "@nestjs/common";
import {
  ConnectedSocket,
  MessageBody,
  OnGatewayConnection,
  SubscribeMessage,
  WebSocketGateway,
} from "@nestjs/websockets";
import type { WebSocket } from "ws";
import type { AuthenticatedRequest } from "./jwt-ws.adapter.js";

/**
 * Spike gateway (W1-B3): proves a JWT-authenticated WebSocket on Fastify + ESM.
 * The real hint gateway (rooms per family, membership checks) is W2-B2.
 */
@WebSocketGateway({ path: "/v1/realtime" })
export class HintsGateway implements OnGatewayConnection {
  private readonly logger = new Logger(HintsGateway.name);
  private readonly userIdBySocket = new WeakMap<WebSocket, string>();

  handleConnection(client: WebSocket, request: AuthenticatedRequest) {
    // The adapter only lets authenticated upgrades through; this guards against a
    // misconfigured adapter (e.g. the default WsAdapter) silently accepting everyone.
    if (!request.identity) {
      this.logger.error(
        "WebSocket connected without an identity; is JwtWsAdapter installed?"
      );
      client.close(1008, "Unauthorized");
      return;
    }
    this.userIdBySocket.set(client, request.identity.userId);
  }

  @SubscribeMessage("echo")
  echo(@ConnectedSocket() client: WebSocket, @MessageBody() data: unknown) {
    return {
      event: "hint",
      data: {
        type: "echo",
        userId: this.userIdBySocket.get(client),
        echo: data,
      },
    };
  }
}
