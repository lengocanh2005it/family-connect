import type { WebSocket } from "ws";
import {
  AccessTokenVerifier,
  type AuthenticatedProfile,
} from "../../auth/application/access-token.js";
import { ConnectSocketUseCase } from "../application/connect-socket.use-case.js";
import { RealtimeHub } from "../application/realtime-hub.js";
import {
  ActiveFamilyMemberships,
  ConversationMemberships,
} from "../application/realtime-memberships.js";
import { HintsGateway } from "./hints.gateway.js";
import type { AuthenticatedRequest } from "./jwt-ws.adapter.js";

const ANA = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa";
const SESSION = "5e5e5e5e-5e5e-4e5e-8e5e-5e5e5e5e5e5e";
const FAMILY = "f1f1f1f1-f1f1-4f1f-8f1f-f1f1f1f1f1f1";

class FakeClient {
  readonly frames: { event: string }[] = [];
  closedWith?: [number, string];
  send(data: string) {
    this.frames.push(JSON.parse(data) as { event: string });
  }
  close(code: number, reason: string) {
    this.closedWith = [code, reason];
  }
}

/** The session is active at the handshake, then signed out before the socket registers. */
class EndedSinceHandshake extends AccessTokenVerifier {
  async authenticate(): Promise<AuthenticatedProfile | null> {
    return null;
  }
}

function setup() {
  const hub = new RealtimeHub();
  const connect = new ConnectSocketUseCase(
    hub,
    new (class extends ActiveFamilyMemberships {
      async listActiveFamilyIds() {
        return [FAMILY];
      }
    })(),
    new (class extends ConversationMemberships {
      async listActiveConversationIds() {
        return [];
      }
    })()
  );
  const gateway = new HintsGateway(connect, hub, new EndedSinceHandshake());
  return { hub, gateway };
}

describe("HintsGateway", () => {
  it("closes a socket whose Auth Session was signed out between the handshake and joining its rooms", async () => {
    const { hub, gateway } = setup();
    const client = new FakeClient();
    const request = {
      headers: { authorization: "Bearer handshake-token" },
      identity: {
        userId: ANA,
        sessionId: SESSION,
        expiresAt: new Date(Date.now() + 60_000),
      },
    } as unknown as AuthenticatedRequest;

    await gateway.handleConnection(client as unknown as WebSocket, request);
    hub.publishToFamily(FAMILY, {
      type: "moment.created",
      familyId: FAMILY,
      momentId: SESSION,
      occurredAt: new Date(),
    });
    gateway.handleDisconnect(client as unknown as WebSocket);

    expect(client.closedWith).toEqual([4001, "Session ended"]);
    expect(client.frames.filter((f) => f.event === "hint")).toEqual([]);
  });
});
