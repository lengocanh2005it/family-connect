/**
 * RED phase – unit tests for computeLocationFreshness()
 *
 * Seam: computeLocationFreshness(params) → LocationFreshnessResult
 *
 * Section 6.4 rules:
 *   FRESH        – valid sample received ≤ 2 min ago
 *   STALE        – valid sample received > 2 min ago, session still active
 *   UNKNOWN      – no valid sample yet, or implausible client timestamp
 *   SHARING_OFF  – no valid sharing session (expired or revoked)
 *   ACCURACY_LOW – flag alongside any state when accuracy > 100 m
 *
 * Key invariant: received_at uses server clock; captured_at is reference only.
 *
 * Boundaries tested:
 *   • 2-minute boundary (FRESH vs STALE)
 *   • expired session → SHARING_OFF
 *   • revoked session → SHARING_OFF
 *   • accuracy exactly 100 m → ACCURACY_LOW NOT set (threshold is > 100 m)
 *   • accuracy 101 m          → ACCURACY_LOW set
 *   • no sample yet           → UNKNOWN
 *   • implausible client timestamp (captured_at far in the future) → UNKNOWN
 *   • session expiring between two reads → FRESH, then SHARING_OFF
 */
import {
  computeLocationFreshness,
  FreshnessStatus,
  type LocationFreshnessInput,
} from "./location-freshness.js";
import { ShareSession, type ShareSessionId } from "./share-session.js";

// ── helpers ────────────────────────────────────────────────────────────────

const NOW = new Date("2026-11-26T10:00:00.000Z");
const ACTIVE_SESSION = new ShareSession({
  id: "share-001" as ShareSessionId,
  ownerId: "user-001",
  familyId: "fam-001",
  expiresAt: new Date("2026-11-26T11:00:00.000Z"),
  revokedAt: null,
});
const EXPIRED_SESSION = new ShareSession({
  id: "share-002" as ShareSessionId,
  ownerId: "user-001",
  familyId: "fam-001",
  expiresAt: new Date("2026-11-26T09:00:00.000Z"), // in the past
  revokedAt: null,
});
const REVOKED_SESSION = new ShareSession({
  id: "share-003" as ShareSessionId,
  ownerId: "user-001",
  familyId: "fam-001",
  expiresAt: new Date("2026-11-26T11:00:00.000Z"),
  revokedAt: new Date("2026-11-26T09:30:00.000Z"),
});

function makeSample(
  receivedAt: Date,
  capturedAt: Date,
  accuracyMeters: number
): LocationFreshnessInput["sample"] {
  return { receivedAt, capturedAt, accuracyMeters };
}

// ── SHARING_OFF ────────────────────────────────────────────────────────────

describe("computeLocationFreshness – SHARING_OFF", () => {
  it("returns SHARING_OFF when session is expired", () => {
    const result = computeLocationFreshness({
      now: NOW,
      session: EXPIRED_SESSION,
      sample: makeSample(
        new Date(NOW.getTime() - 60_000),
        new Date(NOW.getTime() - 60_000),
        50
      ),
    });
    expect(result.status).toBe(FreshnessStatus.SHARING_OFF);
    expect(result.accuracyLow).toBe(false);
  });

  it("returns SHARING_OFF when session is revoked", () => {
    const result = computeLocationFreshness({
      now: NOW,
      session: REVOKED_SESSION,
      sample: makeSample(
        new Date(NOW.getTime() - 30_000),
        new Date(NOW.getTime() - 30_000),
        20
      ),
    });
    expect(result.status).toBe(FreshnessStatus.SHARING_OFF);
  });

  it("returns SHARING_OFF with no sample when session is expired", () => {
    const result = computeLocationFreshness({
      now: NOW,
      session: EXPIRED_SESSION,
      sample: null,
    });
    expect(result.status).toBe(FreshnessStatus.SHARING_OFF);
  });
});

// ── UNKNOWN ────────────────────────────────────────────────────────────────

describe("computeLocationFreshness – UNKNOWN", () => {
  it("returns UNKNOWN when there is no sample yet (session active)", () => {
    const result = computeLocationFreshness({
      now: NOW,
      session: ACTIVE_SESSION,
      sample: null,
    });
    expect(result.status).toBe(FreshnessStatus.UNKNOWN);
  });

  it("returns UNKNOWN when captured_at is implausibly in the future (> 5 min ahead of server clock)", () => {
    // Client clock is 10 minutes ahead of server – implausible
    const capturedAt = new Date(NOW.getTime() + 10 * 60_000);
    const result = computeLocationFreshness({
      now: NOW,
      session: ACTIVE_SESSION,
      sample: makeSample(
        new Date(NOW.getTime() - 10_000), // receivedAt is fine
        capturedAt, // captured_at is 10 min in the future
        101
      ),
    });
    expect(result).toEqual({
      status: FreshnessStatus.UNKNOWN,
      accuracyLow: true,
    });
  });

  it("does NOT return UNKNOWN for a captured_at slightly ahead (≤ 5 min drift is tolerated)", () => {
    // 2-minute clock skew is within tolerance; freshness still from receivedAt
    const capturedAt = new Date(NOW.getTime() + 2 * 60_000);
    const result = computeLocationFreshness({
      now: NOW,
      session: ACTIVE_SESSION,
      sample: makeSample(
        new Date(NOW.getTime() - 60_000), // receivedAt: 1 min ago → FRESH
        capturedAt,
        30
      ),
    });
    expect(result.status).toBe(FreshnessStatus.FRESH);
  });
});

// ── FRESH vs STALE (the 2-minute boundary) ────────────────────────────────

describe("computeLocationFreshness – FRESH / STALE boundary", () => {
  it("returns FRESH when receivedAt is exactly 2 minutes ago (boundary inclusive)", () => {
    const receivedAt = new Date(NOW.getTime() - 2 * 60_000);
    const result = computeLocationFreshness({
      now: NOW,
      session: ACTIVE_SESSION,
      sample: makeSample(receivedAt, receivedAt, 30),
    });
    expect(result.status).toBe(FreshnessStatus.FRESH);
  });

  it("returns STALE when receivedAt is 2 minutes and 1 ms ago (boundary: just crossed)", () => {
    const receivedAt = new Date(NOW.getTime() - 2 * 60_000 - 1);
    const result = computeLocationFreshness({
      now: NOW,
      session: ACTIVE_SESSION,
      sample: makeSample(receivedAt, receivedAt, 30),
    });
    expect(result.status).toBe(FreshnessStatus.STALE);
  });

  it("returns FRESH when receivedAt is 1 minute ago", () => {
    const receivedAt = new Date(NOW.getTime() - 60_000);
    const result = computeLocationFreshness({
      now: NOW,
      session: ACTIVE_SESSION,
      sample: makeSample(receivedAt, receivedAt, 30),
    });
    expect(result.status).toBe(FreshnessStatus.FRESH);
  });

  it("returns STALE when receivedAt is 5 minutes ago (session still active)", () => {
    const receivedAt = new Date(NOW.getTime() - 5 * 60_000);
    const result = computeLocationFreshness({
      now: NOW,
      session: ACTIVE_SESSION,
      sample: makeSample(receivedAt, receivedAt, 30),
    });
    expect(result.status).toBe(FreshnessStatus.STALE);
  });
});

// ── ACCURACY_LOW flag ──────────────────────────────────────────────────────

describe("computeLocationFreshness – ACCURACY_LOW flag", () => {
  const receivedAt = new Date(NOW.getTime() - 60_000); // 1 min ago → FRESH

  it("does NOT set accuracyLow when accuracy is exactly 100 m (threshold boundary)", () => {
    const result = computeLocationFreshness({
      now: NOW,
      session: ACTIVE_SESSION,
      sample: makeSample(receivedAt, receivedAt, 100),
    });
    expect(result.status).toBe(FreshnessStatus.FRESH);
    expect(result.accuracyLow).toBe(false);
  });

  it("sets accuracyLow when accuracy is 101 m (just over threshold)", () => {
    const result = computeLocationFreshness({
      now: NOW,
      session: ACTIVE_SESSION,
      sample: makeSample(receivedAt, receivedAt, 101),
    });
    expect(result.status).toBe(FreshnessStatus.FRESH); // status unchanged
    expect(result.accuracyLow).toBe(true);
  });

  it("sets accuracyLow on STALE as well (flag is independent of status)", () => {
    const staleReceivedAt = new Date(NOW.getTime() - 5 * 60_000);
    const result = computeLocationFreshness({
      now: NOW,
      session: ACTIVE_SESSION,
      sample: makeSample(staleReceivedAt, staleReceivedAt, 200),
    });
    expect(result.status).toBe(FreshnessStatus.STALE);
    expect(result.accuracyLow).toBe(true);
  });

  it("does not set accuracyLow when no sample (UNKNOWN)", () => {
    const result = computeLocationFreshness({
      now: NOW,
      session: ACTIVE_SESSION,
      sample: null,
    });
    expect(result.status).toBe(FreshnessStatus.UNKNOWN);
    expect(result.accuracyLow).toBe(false);
  });
});

// ── freshness uses receivedAt, NOT captured_at ────────────────────────────

describe("computeLocationFreshness – receivedAt takes precedence over capturedAt", () => {
  it("is FRESH even when captured_at is old, as long as received_at is recent", () => {
    // Client sent an old sample; server received it just now → FRESH
    const result = computeLocationFreshness({
      now: NOW,
      session: ACTIVE_SESSION,
      sample: {
        receivedAt: new Date(NOW.getTime() - 30_000), // 30 s ago (FRESH)
        capturedAt: new Date(NOW.getTime() - 10 * 60_000), // 10 min ago (irrelevant)
        accuracyMeters: 30,
      },
    });
    expect(result.status).toBe(FreshnessStatus.FRESH);
  });

  it("is STALE when received_at is old, even if captured_at is recent", () => {
    const result = computeLocationFreshness({
      now: NOW,
      session: ACTIVE_SESSION,
      sample: {
        receivedAt: new Date(NOW.getTime() - 5 * 60_000), // 5 min ago (STALE)
        capturedAt: new Date(NOW.getTime() - 10_000), // 10 s ago (ignored)
        accuracyMeters: 30,
      },
    });
    expect(result.status).toBe(FreshnessStatus.STALE);
  });
});

// ── session expiry between reads (F10 matrix) ──────────────────────────────

describe("computeLocationFreshness – session expiring between reads", () => {
  it("flips from FRESH to SHARING_OFF when the session expires between two reads", () => {
    const session = new ShareSession({
      id: "share-expire-between-reads" as ShareSessionId,
      ownerId: "user-001",
      familyId: "fam-001",
      expiresAt: new Date(NOW.getTime() + 60_000),
      revokedAt: null,
    });
    const sample = makeSample(
      new Date(NOW.getTime() - 10_000),
      new Date(NOW.getTime() - 10_000),
      30
    );

    const before = computeLocationFreshness({ now: NOW, session, sample });
    expect(before.status).toBe(FreshnessStatus.FRESH);

    const after = computeLocationFreshness({
      now: new Date(NOW.getTime() + 61_000),
      session,
      sample,
    });
    expect(after).toEqual({
      status: FreshnessStatus.SHARING_OFF,
      accuracyLow: false,
    });
  });

  it("does NOT return UNKNOWN when captured_at is exactly 5 minutes ahead (boundary tolerated)", () => {
    const capturedAt = new Date(NOW.getTime() + 5 * 60_000);
    const result = computeLocationFreshness({
      now: NOW,
      session: ACTIVE_SESSION,
      sample: makeSample(new Date(NOW.getTime() - 10_000), capturedAt, 30),
    });
    expect(result.status).toBe(FreshnessStatus.FRESH);
  });
});
