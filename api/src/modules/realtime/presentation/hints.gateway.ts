import { Logger } from "@nestjs/common";
import {
  OnGatewayConnection,
  OnGatewayDisconnect,
  WebSocketGateway,
} from "@nestjs/websockets";
import type { WebSocket } from "ws";
import { AccessTokenVerifier } from "../../auth/application/access-token.js";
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
  private readonly expiryTimers = new WeakMap<WebSocket, NodeJS.Timeout>();

  constructor(
    private readonly connectSocket: ConnectSocketUseCase,
    private readonly hub: RealtimeHub,
    private readonly verifier: AccessTokenVerifier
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
    // A socket lives no longer than its access token, so an ended Auth Session stops
    // receiving hints within one token lifetime (at most 15 minutes).
    const expiry = setTimeout(
      () => client.close(4001, "Token expired"),
      request.identity.expiresAt.getTime() - Date.now()
    );
    expiry.unref();
    this.expiryTimers.set(client, expiry);
    try {
      const { userId, sessionId } = request.identity;
      await this.connectSocket.execute(client, userId, sessionId);
      // A sign-out that landed between the handshake check and the socket registering
      // found no socket to close. The socket is registered now, so check once more.
      if (!(await this.verifier.authenticate(request.headers.authorization))) {
        this.hub.disconnect(client);
        client.close(4001, "Session ended");
      }
    } catch (error) {
      this.logger.error(`Could not load realtime rooms: ${String(error)}`);
      this.hub.disconnect(client);
      client.close(1011, "Rooms unavailable");
    }
  }

  handleDisconnect(client: WebSocket) {
    clearTimeout(this.expiryTimers.get(client));
    this.hub.disconnect(client);
  }
}
