import { jest } from "@jest/globals";
import type { WebSocket } from "ws";
import {
  AccessTokenVerifier,
  type AuthenticatedAccess,
} from "../../auth/application/access-token.js";
import { AuthSessionEvents } from "../../auth/application/auth-session-events.js";
import { RealtimeAccess } from "../application/realtime-access.js";
import { RealtimeHub } from "../application/realtime-hub.js";
import { HintsGateway } from "./hints.gateway.js";
import type { AuthenticatedRequest } from "./jwt-ws.adapter.js";

const PROFILE = "3ebc6e71-ad85-4ebc-8d84-5c6f7a8b9ca3";
const NOTIFICATION = "50de8093-cfa7-40de-8fa6-7e8b9cadbec5";
const SESSION = "7a1b2c3d-4e5f-4a6b-8c7d-8e9f0a1b2c3d";
const OTHER_SESSION = "8b2c3d4e-5f6a-4b7c-9d8e-9f0a1b2c3d4e";
const TOKEN_LIFETIME_MS = 900_000;

class NoFamilies extends RealtimeAccess {
  async listFamilyIds(): Promise<string[]> {
    return [];
  }
  async canReadFamily() {
    return false;
  }
  async canReadConversation() {
    return false;
  }
}

/**
 * Stands for the auth port: like the real one, it refuses an expired token and
 * a session that has ended (`ended`).
 */
class FakeVerifier extends AccessTokenVerifier {
  ended = new Set<string>();
  async authenticate(authorization?: string) {
    const identity = JSON.parse(authorization ?? "null") as
      (Omit<AuthenticatedAccess, "expiresAt"> & { expiresAt: string }) | null;
    if (!identity || this.ended.has(identity.sessionId)) return null;
    const expiresAt = new Date(identity.expiresAt);
    return expiresAt.getTime() > Date.now() ? { ...identity, expiresAt } : null;
  }
}

class FakeSocket {
  frames: Array<{ event: string }> = [];
  closes: Array<[number, string]> = [];
  send(data: string) {
    this.frames.push(JSON.parse(data));
  }
  close(code: number, reason: string) {
    this.closes.push([code, reason]);
    if (this.failsToClose) throw new Error("socket already destroyed");
  }
  failsToClose = false;
}

describe("HintsGateway token expiry and sign-out", () => {
  let hub: RealtimeHub;
  let sessions: AuthSessionEvents;
  let verifier: FakeVerifier;
  let gateway: HintsGateway;

  beforeEach(() => {
    jest.useFakeTimers();
    hub = new RealtimeHub(new NoFamilies());
    sessions = new AuthSessionEvents();
    verifier = new FakeVerifier();
    gateway = new HintsGateway(
      hub,
      { now: () => new Date() },
      sessions,
      verifier
    );
    gateway.onModuleInit();
  });

  afterEach(() => {
    // A held rooms load that was never reached must not leak into the next test.
    jest.restoreAllMocks();
    jest.useRealTimers();
  });

  /** Starts a connection; `connected` settles once its rooms have loaded. */
  function open(lifetimeMs = TOKEN_LIFETIME_MS, sessionId = SESSION) {
    const socket = new FakeSocket();
    const identity = {
      userId: PROFILE,
      sessionId,
      expiresAt: new Date(Date.now() + lifetimeMs),
    };
    const connected = gateway.handleConnection(
      socket as unknown as WebSocket,
      {
        identity,
        // The fake verifier reads the identity back from the header.
        headers: { authorization: JSON.stringify(identity) },
      } as AuthenticatedRequest
    );
    return { socket, connected };
  }

  /**
   * Makes the next rooms load wait. `started` settles once the gateway is in
   * that load; `release` lets it finish.
   */
  function holdRoomsLoad() {
    let release!: () => void;
    let begin!: () => void;
    const started = new Promise<void>((resolve) => (begin = resolve));
    jest
      .spyOn(NoFamilies.prototype, "listFamilyIds")
      .mockImplementationOnce(() => {
        begin();
        return new Promise<string[]>(
          (resolve) => (release = () => resolve([]))
        );
      });
    return { started, release: () => release() };
  }

  async function connect(lifetimeMs?: number, sessionId?: string) {
    const { socket, connected } = open(lifetimeMs, sessionId);
    await connected;
    return socket;
  }

  const disconnect = (socket: FakeSocket) =>
    gateway.handleDisconnect(socket as unknown as WebSocket);

  const notify = () =>
    hub.publishToProfiles([PROFILE], {
      type: "notification.created",
      notificationId: NOTIFICATION,
      occurredAt: new Date(),
    });

  it("closes the socket with 4001 at the token's deadline, not before", async () => {
    const socket = await connect();

    jest.advanceTimersByTime(TOKEN_LIFETIME_MS - 1);
    expect(socket.closes).toEqual([]);

    jest.advanceTimersByTime(1);
    expect(socket.closes).toEqual([[4001, "Token expired"]]);
  });

  it("sends no hint after the deadline, even before the client finishes closing", async () => {
    const socket = await connect();
    await notify();
    expect(socket.frames.map((f) => f.event)).toEqual(["ready", "hint"]);

    jest.advanceTimersByTime(TOKEN_LIFETIME_MS);
    await notify();

    expect(socket.frames.map((f) => f.event)).toEqual(["ready", "hint"]);
  });

  it("closes at once when the token expired between the handshake and the connect", async () => {
    const socket = await connect(-1);

    // Already closed, without waiting a turn for the timer, and never ready:
    // a hint published in that turn must not reach an expired socket.
    expect(socket.closes).toEqual([[4001, "Token expired"]]);
    await notify();
    expect(socket.frames).toEqual([]);
    expect(jest.getTimerCount()).toBe(0);
  });

  it("does not close early when the deadline is beyond the longest timer", async () => {
    // Node runs a timer longer than 2^31 - 1 ms after 1 ms instead.
    const fortyDays = 40 * 86_400_000;
    const socket = await connect(fortyDays);

    jest.advanceTimersByTime(TOKEN_LIFETIME_MS);

    expect(socket.closes).toEqual([]);
  });

  it("closes without ready when the token expires while the rooms load", async () => {
    const rooms = holdRoomsLoad();
    const { socket, connected } = open(1000);
    await rooms.started;

    // The clock passes the deadline, but the timer has not run yet.
    jest.setSystemTime(Date.now() + 1000);
    rooms.release();
    await connected;

    expect(socket.closes).toEqual([[4001, "Token expired"]]);
    expect(socket.frames).toEqual([]);
  });

  it("leaves no timer behind once the client disconnects", async () => {
    const socket = await connect();
    expect(jest.getTimerCount()).toBe(1);

    disconnect(socket);

    expect(jest.getTimerCount()).toBe(0);
    jest.advanceTimersByTime(TOKEN_LIFETIME_MS);
    expect(socket.closes).toEqual([]);
  });

  it("leaves no timer behind once the token has expired", async () => {
    const socket = await connect();

    jest.advanceTimersByTime(TOKEN_LIFETIME_MS);
    disconnect(socket);

    expect(jest.getTimerCount()).toBe(0);
    expect(socket.closes).toHaveLength(1);
  });

  it("leaves no timer behind when the rooms cannot be loaded", async () => {
    jest
      .spyOn(NoFamilies.prototype, "listFamilyIds")
      .mockRejectedValueOnce(new Error("database down"));

    const socket = await connect();

    expect(socket.closes).toEqual([[1011, "Rooms unavailable"]]);
    expect(jest.getTimerCount()).toBe(0);
  });

  it("leaves no timer behind when the client disconnects while its rooms load", async () => {
    const rooms = holdRoomsLoad();
    const { socket, connected } = open();
    await rooms.started;

    disconnect(socket);
    rooms.release();
    await connected;

    expect(jest.getTimerCount()).toBe(0);
    expect(socket.frames).toEqual([]);
  });

  it("closes every socket of a signed-out session with 4001 at once, and no other", async () => {
    const first = await connect();
    const second = await connect();
    const otherSession = await connect(TOKEN_LIFETIME_MS, OTHER_SESSION);

    sessions.sessionEnded(SESSION);

    expect(first.closes).toEqual([[4001, "Session ended"]]);
    expect(second.closes).toEqual([[4001, "Session ended"]]);
    expect(otherSession.closes).toEqual([]);
    // Only the other session's deadline is still pending.
    expect(jest.getTimerCount()).toBe(1);
  });

  it("sends no hint to a signed-out session, even before the client finishes closing", async () => {
    const signedOut = await connect();
    const otherSession = await connect(TOKEN_LIFETIME_MS, OTHER_SESSION);

    sessions.sessionEnded(SESSION);
    await notify();

    expect(signedOut.frames.map((f) => f.event)).toEqual(["ready"]);
    expect(otherSession.frames.map((f) => f.event)).toEqual(["ready", "hint"]);
  });

  it("closes a socket whose session is signed out while its rooms load", async () => {
    const rooms = holdRoomsLoad();
    const { socket, connected } = open();
    await rooms.started;

    sessions.sessionEnded(SESSION);
    rooms.release();
    await connected;

    expect(socket.closes).toEqual([[4001, "Session ended"]]);
    expect(socket.frames).toEqual([]);
    expect(jest.getTimerCount()).toBe(0);
  });

  it("closes a socket whose session was signed out between the handshake and the connect", async () => {
    // The handshake saw an active session; the logout committed, and was
    // announced, before this socket was known to the gateway.
    verifier.ended.add(SESSION);

    const socket = await connect();
    await notify();

    expect(socket.closes).toEqual([[4001, "Session ended"]]);
    expect(socket.frames).toEqual([]);
    expect(jest.getTimerCount()).toBe(0);
  });

  it("closes a socket whose session is signed out while the session check runs", async () => {
    // Pins the order: the socket must be known to the gateway before the check
    // starts. This check read an active session; the logout is announced while
    // it is still in flight, so only the announcement can close the socket.
    let finishCheck!: () => void;
    let begin!: () => void;
    const checking = new Promise<void>((resolve) => (begin = resolve));
    const stillActive = verifier.authenticate.bind(verifier);
    jest
      .spyOn(verifier, "authenticate")
      .mockImplementationOnce(async (authorization) => {
        const identity = await stillActive(authorization);
        begin();
        await new Promise<void>((resolve) => (finishCheck = resolve));
        return identity;
      });
    const { socket, connected } = open();
    await checking;

    sessions.sessionEnded(SESSION);
    finishCheck();
    await connected;
    await notify();

    expect(socket.closes).toEqual([[4001, "Session ended"]]);
    expect(socket.frames).toEqual([]);
    expect(jest.getTimerCount()).toBe(0);
  });

  it("refuses the socket when the session cannot be checked", async () => {
    jest
      .spyOn(verifier, "authenticate")
      .mockRejectedValueOnce(new Error("database down"));

    const socket = await connect();

    expect(socket.closes).toEqual([[1011, "Rooms unavailable"]]);
    expect(socket.frames).toEqual([]);
    expect(jest.getTimerCount()).toBe(0);
  });

  it("closes a session's other sockets even when one of them fails to close", async () => {
    const broken = await connect();
    const healthy = await connect();
    broken.failsToClose = true;

    sessions.sessionEnded(SESSION);
    await notify();

    expect(healthy.closes).toEqual([[4001, "Session ended"]]);
    expect(broken.frames.map((f) => f.event)).toEqual(["ready"]);
    expect(jest.getTimerCount()).toBe(0);
  });

  it("closes a signed-out socket once, not again at its token's deadline", async () => {
    const socket = await connect();

    sessions.sessionEnded(SESSION);
    disconnect(socket);
    jest.advanceTimersByTime(TOKEN_LIFETIME_MS);
    sessions.sessionEnded(SESSION);

    expect(socket.closes).toHaveLength(1);
  });

  it("stops listening for ended sessions when the module is destroyed", async () => {
    const socket = await connect();

    gateway.onModuleDestroy();
    sessions.sessionEnded(SESSION);

    expect(socket.closes).toEqual([]);
  });
});
