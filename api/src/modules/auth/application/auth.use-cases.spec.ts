import { jest } from "@jest/globals";
import { createHash } from "node:crypto";
import type { AccessTokenCodec } from "./access-token.js";
import type { AuthRepository, AuthSession } from "./auth.repository.js";
import {
  LoginUseCase,
  LogoutUseCase,
  RefreshUseCase,
  RegisterUseCase,
  VerifyAccessToken,
} from "./auth.use-cases.js";
import { AuthSessionEvents } from "./auth-session-events.js";

const seconds = 1000;
const day = 86_400 * seconds;

function setup() {
  let time = Date.parse("2026-11-28T10:00:00Z");
  let id = 0;
  const profiles = new Map<
    string,
    { profileId: string; passwordHash: string }
  >();
  const sessions = new Map<string, AuthSession>();
  const tokens = new Map<string, { sessionId: string; rotated: boolean }>();
  const repo: AuthRepository = {
    async createProfile(email, _name, passwordHash) {
      if (profiles.has(email)) return null;
      const profileId = "profile";
      profiles.set(email, { profileId, passwordHash });
      return profileId;
    },
    async findCredentials(email) {
      return profiles.get(email) ?? null;
    },
    async createSession(session, tokenHash) {
      sessions.set(session.id, session);
      tokens.set(tokenHash, { sessionId: session.id, rotated: false });
    },
    async rotate(key, replacement, issue) {
      const token = tokens.get(key);
      const session = token && sessions.get(token.sessionId);
      if (!token || token.rotated || !session) return null;
      const result = issue(session);
      token.rotated = true;
      tokens.set(replacement, { sessionId: session.id, rotated: false });
      return result;
    },
    async endSession(key) {
      const token = tokens.get(key);
      if (!token || !sessions.delete(token.sessionId)) return null;
      return token.sessionId;
    },
    async isActive(sessionId, profileId, now) {
      const session = sessions.get(sessionId);
      return (
        !!session && session.profileId === profileId && session.expiresAt > now
      );
    },
  };
  const verify = jest.fn(
    async (raw: string, hash?: string) => hash === `hash:${raw}`
  );
  const hasher = { hash: async (raw: string) => `hash:${raw}`, verify };
  const codec: AccessTokenCodec = {
    sign: (identity, issuedAt, expiresIn) =>
      JSON.stringify({
        ...identity,
        expiresAtSeconds: issuedAt + expiresIn,
      }),
    verify: (token) => JSON.parse(token),
  };
  const clock = { now: () => new Date(time) };
  const registration = new RegisterUseCase(repo, hasher);
  const login = new LoginUseCase(repo, hasher, codec, clock, {
    next: () => `session-${++id}`,
  });
  const refresh = new RefreshUseCase(repo, codec, clock);
  const events = new AuthSessionEvents();
  const endedSessions: string[] = [];
  events.onSessionEnded((sessionId) => endedSessions.push(sessionId));
  const logout = new LogoutUseCase(repo, events);
  const verifier = new VerifyAccessToken(repo, codec, clock);
  const service = {
    refresh: refresh.execute.bind(refresh),
    logout: logout.execute.bind(logout),
    login: login.execute.bind(login),
    authenticate: verifier.authenticate.bind(verifier),
  };
  const email = "member@example.test";
  const password = " a test phrase ";
  return {
    service,
    events,
    endedSessions,
    verify,
    tokens,
    email,
    password,
    advance: (ms: number) => {
      time += ms;
    },
    register: () => registration.execute(email, "Member", password),
    login: () => service.login(email, password),
  };
}

describe("Auth use cases", () => {
  it("registers and rejects a duplicate Profile email", async () => {
    const { register } = setup();
    await expect(register()).resolves.toEqual({ id: "profile" });
    await expect(register()).rejects.toMatchObject({
      code: "EMAIL_ALREADY_EXISTS",
    });
  });

  it("runs verification for a missing Profile and returns the same error as a wrong password", async () => {
    const { login, register, service, email, verify } = setup();
    await expect(login()).rejects.toMatchObject({ code: "UNAUTHORIZED" });
    expect(verify).toHaveBeenCalledWith(" a test phrase ", undefined);
    await register();
    await expect(service.login(email, "incorrect")).rejects.toMatchObject({
      code: "UNAUTHORIZED",
    });
  });

  it("keeps the session deadline and rejects a rotated token without revoking the replacement", async () => {
    const { register, login, advance, service, tokens } = setup();
    await register();
    const first = await login();
    expect(first.expiresIn).toBe(900);
    expect(tokens.has(first.refreshToken)).toBe(false);
    expect(
      tokens.has(createHash("sha256").update(first.refreshToken).digest("hex"))
    ).toBe(true);
    advance(30 * day - 5 * seconds);
    const replacement = await service.refresh(first.refreshToken);
    expect(replacement.expiresIn).toBe(5);
    await expect(service.refresh(first.refreshToken)).rejects.toMatchObject({
      code: "UNAUTHORIZED",
    });
    await expect(
      service.authenticate(`Bearer ${replacement.accessToken}`)
    ).resolves.toEqual({
      userId: "profile",
      sessionId: "session-1",
      // The token's own deadline, for callers that hold a connection open.
      expiresAt: new Date(Date.parse("2026-11-28T10:00:00Z") + 30 * day),
    });
    advance(5 * seconds);
    await expect(
      service.refresh(replacement.refreshToken)
    ).rejects.toMatchObject({ code: "UNAUTHORIZED" });
  });

  it("logs out the session identified by an old token and leaves another login active", async () => {
    const { register, login, service, endedSessions } = setup();
    await register();
    const original = await login();
    const other = await login();
    const renewed = await service.refresh(original.refreshToken);
    await service.logout(original.refreshToken);
    // Announced once, for that session only, so its open connections can close.
    expect(endedSessions).toEqual(["session-1"]);
    await service.logout(original.refreshToken);
    await service.logout("unknown-token");
    expect(endedSessions).toEqual(["session-1"]);
    await expect(
      service.authenticate(`Bearer ${renewed.accessToken}`)
    ).resolves.toBeNull();
    await expect(service.refresh(renewed.refreshToken)).rejects.toMatchObject({
      code: "UNAUTHORIZED",
    });
    await expect(
      service.authenticate(`Bearer ${other.accessToken}`)
    ).resolves.toMatchObject({ userId: "profile", sessionId: "session-2" });
  });

  it("logs out even when a listener for the ended session fails", async () => {
    const { register, login, service, events, endedSessions } = setup();
    events.onSessionEnded(() => {
      throw new Error("listener down");
    });
    const later: string[] = [];
    events.onSessionEnded((sessionId) => later.push(sessionId));
    await register();
    const tokens = await login();

    await expect(service.logout(tokens.refreshToken)).resolves.toBeUndefined();

    expect(endedSessions).toEqual(["session-1"]);
    expect(later).toEqual(["session-1"]);
    await expect(
      service.authenticate(`Bearer ${tokens.accessToken}`)
    ).resolves.toBeNull();
  });
});
