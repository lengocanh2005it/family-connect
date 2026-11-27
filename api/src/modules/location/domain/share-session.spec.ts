/**
 * RED phase – unit tests for ShareSession.isActive(now)
 *
 * Seams under test:
 *   ShareSession.isActive(now: Date) → boolean
 *
 * Boundaries:
 *   • share not yet expired and not revoked  → true
 *   • share expired (expiresAt <= now)        → false
 *   • share revoked (revokedAt set)           → false
 *   • share both expired AND revoked          → false
 */
import { ShareSession, type ShareSessionId } from "./share-session.js";

describe("ShareSession.isActive", () => {
  const BASE = new Date("2026-11-26T10:00:00.000Z");

  function makeSession(
    overrides: Partial<{ expiresAt: Date; revokedAt: Date | null }>
  ): ShareSession {
    return new ShareSession({
      id: "share-001" as ShareSessionId,
      ownerId: "user-001",
      familyId: "fam-001",
      expiresAt: overrides.expiresAt ?? new Date("2026-11-26T11:00:00.000Z"),
      revokedAt: overrides.revokedAt !== undefined ? overrides.revokedAt : null,
    });
  }

  it("is active when not expired and not revoked", () => {
    const session = makeSession({
      expiresAt: new Date("2026-11-26T11:00:00.000Z"),
      revokedAt: null,
    });
    // now is 10:00, expires at 11:00 → still active
    expect(session.isActive(BASE)).toBe(true);
  });

  it("is inactive when expiresAt is exactly now (boundary: expired)", () => {
    const session = makeSession({ expiresAt: BASE, revokedAt: null });
    // expiresAt === now → expired
    expect(session.isActive(BASE)).toBe(false);
  });

  it("is inactive when expiresAt is in the past", () => {
    const session = makeSession({
      expiresAt: new Date("2026-11-26T09:59:59.000Z"),
      revokedAt: null,
    });
    expect(session.isActive(BASE)).toBe(false);
  });

  it("is inactive when revoked even if not yet expired", () => {
    const session = makeSession({
      expiresAt: new Date("2026-11-26T11:00:00.000Z"),
      revokedAt: new Date("2026-11-26T09:30:00.000Z"),
    });
    expect(session.isActive(BASE)).toBe(false);
  });

  it("is inactive when both expired and revoked", () => {
    const session = makeSession({
      expiresAt: new Date("2026-11-26T09:00:00.000Z"),
      revokedAt: new Date("2026-11-26T08:00:00.000Z"),
    });
    expect(session.isActive(BASE)).toBe(false);
  });

  it("is active 1 ms before expiry (boundary: still fresh)", () => {
    const oneSecondBefore = new Date(BASE.getTime() - 1);
    const session = makeSession({ expiresAt: BASE, revokedAt: null });
    expect(session.isActive(oneSecondBefore)).toBe(true);
  });
});
