import { Logger } from "@nestjs/common";
import {
  ConnectedSocket,
  MessageBody,
  OnGatewayConnection,
  SubscribeMessage,
  WebSocketGateway,
} from "@nestjs/websockets";
import type { WebSocket } from "ws";
import { RealtimeEvictionPort } from "../application/realtime-eviction.port.js";
import type { AuthenticatedRequest } from "./jwt-ws.adapter.js";

/**
 * Spike gateway (W1-B3): proves a JWT-authenticated WebSocket on Fastify + ESM.
 * The real hint gateway (rooms per family, membership checks) is W2-B2.
 */
@WebSocketGateway({ path: "/v1/realtime" })
export class HintsGateway
  extends RealtimeEvictionPort
  implements OnGatewayConnection
{
  private readonly logger = new Logger(HintsGateway.name);
  private readonly userIdBySocket = new WeakMap<WebSocket, string>();
  private readonly socketsByUser = new Map<string, Set<WebSocket>>();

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
    const { userId } = request.identity;
    this.userIdBySocket.set(client, userId);
    const sockets = this.socketsByUser.get(userId) ?? new Set<WebSocket>();
    sockets.add(client);
    this.socketsByUser.set(userId, sockets);
    client.once("close", () => {
      sockets.delete(client);
      if (sockets.size === 0) this.socketsByUser.delete(userId);
    });
  }

  /**
   * Removes the Profile's sockets after a Family membership revocation. Idempotent.
   *
   * W2-B2 limitation: this spike gateway tracks sockets per user, not per
   * Family/chat room, so it cannot scope eviction to one Family. Closing all
   * of the user's sockets is the safer behavior under the one-active-Family
   * invariant (the revoked Family is their only active Family). When W2-B2
   * room membership lands, scope the close by the already-threaded familyId.
   */
  async evictFromFamily(userId: string, familyId: string): Promise<void> {
    const sockets = this.socketsByUser.get(userId);
    if (!sockets || sockets.size === 0) return;
    this.logger.debug(
      `Evicting user ${userId} from family ${familyId} (${sockets.size} socket(s))`
    );
    for (const socket of [...sockets]) {
      socket.close(4001, "Evicted from Family");
    }
    this.socketsByUser.delete(userId);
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
