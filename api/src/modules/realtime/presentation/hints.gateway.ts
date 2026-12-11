import { Logger } from "@nestjs/common";
import {
  OnGatewayConnection,
  OnGatewayDisconnect,
  WebSocketGateway,
} from "@nestjs/websockets";
import type { WebSocket } from "ws";
import { Clock } from "../../../shared/clock.js";
import { RealtimeHub } from "../application/realtime-hub.js";
import type { AuthenticatedRequest } from "./jwt-ws.adapter.js";

/** Close code for "your access token is no longer valid: refresh, then reconnect". */
const CLOSE_TOKEN_EXPIRED = 4001;
/** The longest delay `setTimeout` accepts; a longer one would fire after 1 ms. */
const MAX_TIMER_MS = 2 ** 31 - 1;

/**
 * Server-to-client hints (contract: docs/contracts/realtime-hints.md). The adapter
 * has already checked the token; here the socket joins the rooms its profile may
 * hear. The client sends nothing: no message handlers, so anything it sends is ignored.
 *
 * A socket outlives the request that authenticated it, so the gateway ends it when
 * its access token expires: one timer per open socket, cleared on disconnect.
 */
@WebSocketGateway({ path: "/v1/realtime" })
export class HintsGateway implements OnGatewayConnection, OnGatewayDisconnect {
  private readonly logger = new Logger(HintsGateway.name);

  private readonly expiryTimers = new Map<WebSocket, NodeJS.Timeout>();

  constructor(
    private readonly hub: RealtimeHub,
    private readonly clock: Clock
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
      // False means the client left while its rooms loaded: nothing to expire.
      if (await this.hub.connect(client, request.identity.userId)) {
        this.closeWhenTokenExpires(client, request.identity.expiresAt);
        client.send(JSON.stringify({ event: "ready" }));
      }
    } catch (error) {
      this.logger.error(`Could not load realtime rooms: ${String(error)}`);
      this.hub.disconnect(client);
      client.close(1011, "Rooms unavailable");
    }
  }

  handleDisconnect(client: WebSocket) {
    clearTimeout(this.expiryTimers.get(client));
    this.expiryTimers.delete(client);
    this.hub.disconnect(client);
  }

  private closeWhenTokenExpires(client: WebSocket, expiresAt: Date) {
    // A token that expired since the handshake gets a zero delay: closed at once.
    // Access tokens live minutes, so the upper bound is only a guard: past it the
    // socket closes early and the client refreshes, which is the safe direction.
    const remaining = expiresAt.getTime() - this.clock.now().getTime();
    const delay = Math.min(Math.max(0, remaining), MAX_TIMER_MS);
    const timer = setTimeout(() => {
      this.expiryTimers.delete(client);
      // Stop hints now; the close handshake may take a while to complete.
      this.hub.disconnect(client);
      client.close(CLOSE_TOKEN_EXPIRED, "Token expired");
    }, delay);
    // An open socket's deadline must not keep a stopping process alive.
    timer.unref();
    this.expiryTimers.set(client, timer);
  }
}
