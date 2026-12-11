import { jest } from "@jest/globals";
import type { WebSocket } from "ws";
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

class FakeSocket {
  frames: Array<{ event: string }> = [];
  closes: Array<[number, string]> = [];
  send(data: string) {
    this.frames.push(JSON.parse(data));
  }
  close(code: number, reason: string) {
    this.closes.push([code, reason]);
  }
}

describe("HintsGateway token expiry and sign-out", () => {
  let hub: RealtimeHub;
  let sessions: AuthSessionEvents;
  let gateway: HintsGateway;

  beforeEach(() => {
    jest.useFakeTimers();
    hub = new RealtimeHub(new NoFamilies());
    sessions = new AuthSessionEvents();
    gateway = new HintsGateway(hub, { now: () => new Date() }, sessions);
    gateway.onModuleInit();
  });

  afterEach(() => {
    jest.useRealTimers();
  });

  /** Starts a connection; `connected` settles once its rooms have loaded. */
  function open(lifetimeMs = TOKEN_LIFETIME_MS, sessionId = SESSION) {
    const socket = new FakeSocket();
    const connected = gateway.handleConnection(
      socket as unknown as WebSocket,
      {
        identity: {
          userId: PROFILE,
          sessionId,
          expiresAt: new Date(Date.now() + lifetimeMs),
        },
      } as AuthenticatedRequest
    );
    return { socket, connected };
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
    let release!: (ids: string[]) => void;
    jest
      .spyOn(NoFamilies.prototype, "listFamilyIds")
      .mockReturnValueOnce(
        new Promise<string[]>((resolve) => (release = resolve))
      );
    const { socket, connected } = open(1000);

    // The clock passes the deadline, but the timer has not run yet.
    jest.setSystemTime(Date.now() + 1000);
    release([]);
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
    let release!: (ids: string[]) => void;
    jest
      .spyOn(NoFamilies.prototype, "listFamilyIds")
      .mockReturnValueOnce(
        new Promise<string[]>((resolve) => (release = resolve))
      );
    const { socket, connected } = open();

    disconnect(socket);
    release([]);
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
    let release!: (ids: string[]) => void;
    jest
      .spyOn(NoFamilies.prototype, "listFamilyIds")
      .mockReturnValueOnce(
        new Promise<string[]>((resolve) => (release = resolve))
      );
    const { socket, connected } = open();

    sessions.sessionEnded(SESSION);
    release([]);
    await connected;

    expect(socket.closes).toEqual([[4001, "Session ended"]]);
    expect(socket.frames).toEqual([]);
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
