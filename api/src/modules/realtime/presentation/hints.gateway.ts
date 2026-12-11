import { Logger, OnModuleDestroy, OnModuleInit } from "@nestjs/common";
import {
  OnGatewayConnection,
  OnGatewayDisconnect,
  WebSocketGateway,
} from "@nestjs/websockets";
import type { WebSocket } from "ws";
import { Clock } from "../../../shared/clock.js";
import { AccessTokenVerifier } from "../../auth/application/access-token.js";
import { AuthSessionEvents } from "../../auth/application/auth-session-events.js";
import { RealtimeHub } from "../application/realtime-hub.js";
import type { AuthenticatedRequest } from "./jwt-ws.adapter.js";

/** Close code for "your credentials are no longer valid: refresh, then reconnect". */
const CLOSE_UNAUTHORIZED = 4001;
/** The longest delay `setTimeout` accepts; a longer one would fire after 1 ms. */
const MAX_TIMER_MS = 2 ** 31 - 1;

/**
 * Server-to-client hints (contract: docs/contracts/realtime-hints.md). The adapter
 * has already checked the token; here the socket joins the rooms its profile may
 * hear. The client sends nothing: no message handlers, so anything it sends is ignored.
 *
 * A socket outlives the request that authenticated it, so the gateway ends it with
 * `4001` when its access token expires (one timer per open socket, cleared on
 * disconnect) or as soon as its Auth Session is signed out.
 */
@WebSocketGateway({ path: "/v1/realtime" })
export class HintsGateway
  implements
    OnGatewayConnection,
    OnGatewayDisconnect,
    OnModuleInit,
    OnModuleDestroy
{
  private readonly logger = new Logger(HintsGateway.name);
  /** Every socket still entitled to hints, with what ends that entitlement. */
  private readonly authorized = new Map<
    WebSocket,
    { sessionId: string; expiry: NodeJS.Timeout }
  >();
  private stopListening = () => {};

  constructor(
    private readonly hub: RealtimeHub,
    private readonly clock: Clock,
    private readonly sessionEvents: AuthSessionEvents,
    private readonly verifier: AccessTokenVerifier
  ) {}

  onModuleInit() {
    this.stopListening = this.sessionEvents.onSessionEnded((sessionId) => {
      for (const [client, held] of [...this.authorized]) {
        if (held.sessionId === sessionId) this.expel(client, "Session ended");
      }
    });
  }

  onModuleDestroy() {
    this.stopListening();
  }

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
    const { userId, sessionId, expiresAt } = request.identity;
    // Before the rooms load, so a sign-out or expiry during the load is not missed.
    this.authorized.set(client, {
      sessionId,
      expiry: this.expelWhenTokenExpires(client, expiresAt),
    });
    try {
      // A logout may have been committed, and announced, after the handshake
      // checked the session but before this socket was registered above. From
      // here on an announcement finds the socket, so one more check closes the gap.
      const stillValid = await this.verifier.authenticate(
        request.headers.authorization
      );
      // Closed or expelled while the check ran: nothing left to do.
      if (!this.authorized.has(client)) return;
      if (!stillValid) {
        // The auth port refuses an expired token as well as an ended session.
        this.expel(
          client,
          this.hasExpired(expiresAt) ? "Token expired" : "Session ended"
        );
        return;
      }
      // False means the socket was closed or expelled while its rooms loaded.
      if (!(await this.hub.connect(client, userId))) return;
      // The token may have expired during the load with its timer yet to run:
      // expel now, so the socket is never ready and no hint slips through.
      if (this.hasExpired(expiresAt)) {
        this.expel(client, "Token expired");
        return;
      }
      client.send(JSON.stringify({ event: "ready" }));
    } catch (error) {
      this.logger.error(`Could not open realtime socket: ${String(error)}`);
      this.forget(client);
      this.hub.disconnect(client);
      client.close(1011, "Rooms unavailable");
    }
  }

  handleDisconnect(client: WebSocket) {
    this.forget(client);
    this.hub.disconnect(client);
  }

  private expelWhenTokenExpires(client: WebSocket, expiresAt: Date) {
    // A token that expired since the handshake gets a zero delay: closed at once.
    // Access tokens live minutes, so the upper bound is only a guard: past it the
    // socket closes early and the client refreshes, which is the safe direction.
    const remaining = expiresAt.getTime() - this.clock.now().getTime();
    const delay = Math.min(Math.max(0, remaining), MAX_TIMER_MS);
    const timer = setTimeout(() => this.expel(client, "Token expired"), delay);
    // An open socket's deadline must not keep a stopping process alive.
    timer.unref();
    return timer;
  }

  private hasExpired(expiresAt: Date) {
    return expiresAt.getTime() <= this.clock.now().getTime();
  }

  /** The socket's credentials are no longer valid: the client must refresh. */
  private expel(client: WebSocket, reason: "Token expired" | "Session ended") {
    this.forget(client);
    // Stop hints now; the close handshake may take a while to complete.
    this.hub.disconnect(client);
    try {
      client.close(CLOSE_UNAUTHORIZED, reason);
    } catch (error) {
      // Already out of its rooms; one bad socket must not spare the others.
      this.logger.warn(`Could not close an expelled socket: ${String(error)}`);
    }
  }

  private forget(client: WebSocket) {
    clearTimeout(this.authorized.get(client)?.expiry);
    this.authorized.delete(client);
  }
}
