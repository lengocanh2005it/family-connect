import { Logger } from "@nestjs/common";
import {
  OnGatewayConnection,
  OnGatewayDisconnect,
  WebSocketGateway,
} from "@nestjs/websockets";
import type { WebSocket } from "ws";
import { ConnectSocketUseCase } from "../application/connect-socket.use-case.js";
import { RealtimeHub } from "../application/realtime-hub.js";
import type { AuthenticatedRequest } from "./jwt-ws.adapter.js";

/**
 * Server-to-client hints (contract: docs/contracts/realtime-hints.md). The adapter has
 * already checked the token; here the socket joins the rooms its profile may hear.
 */
@WebSocketGateway({ path: "/v1/realtime" })
export class HintsGateway implements OnGatewayConnection, OnGatewayDisconnect {
  private readonly logger = new Logger(HintsGateway.name);

  constructor(
    private readonly connectSocket: ConnectSocketUseCase,
    private readonly hub: RealtimeHub
  ) {}

  async handleConnection(client: WebSocket, request: AuthenticatedRequest) {
    // The adapter only lets authenticated upgrades through; this guards against a
    // misconfigured adapter (e.g. the default WsAdapter) silently accepting everyone.
    if (!request.identity) {
      this.logger.error(
        "WebSocket connected without an identity; is JwtWsAdapter installed?"
      );
      client.close(1008, "Unauthorized");
      return;
    }
    try {
      await this.connectSocket.execute(client, request.identity.userId);
    } catch (error) {
      this.logger.error(`Could not load realtime rooms: ${String(error)}`);
      this.hub.disconnect(client);
      client.close(1011, "Rooms unavailable");
    }
  }

  handleDisconnect(client: WebSocket) {
    this.hub.disconnect(client);
  }
}
