/**
 * LocationFreshness – domain value objects and pure computation.
 *
 * Layer: domain  (pure TypeScript – NO Prisma, NestJS, or infra imports)
 *
 * Section 6.4 rules (summarised):
 *   FRESH        – valid sample received_at ≤ FRESHNESS_WINDOW_MS ago
 *   STALE        – valid sample received_at > FRESHNESS_WINDOW_MS ago,
 *                  but the session is still active
 *   UNKNOWN      – session active, but no sample yet OR captured_at is
 *                  implausibly far in the future (client clock skew)
 *   SHARING_OFF  – session is expired or revoked
 *   ACCURACY_LOW – flag (not a status) when accuracyMeters > ACCURACY_THRESHOLD_M;
 *                  shown alongside the status, never overrides it
 *
 * Key invariant: freshness is computed from server-side received_at.
 *   captured_at is validated only for plausibility; it never drives freshness.
 */

import { ShareSession } from "./share-session.js";

// ── Constants ──────────────────────────────────────────────────────────────

/** Sample is FRESH if received within this window (Section 6.4: 2 minutes). */
const FRESHNESS_WINDOW_MS = 2 * 60 * 1_000; // 120 000 ms

/** ACCURACY_LOW is flagged when accuracy is worse than this (Section 6.4: 100 m threshold means > 100 m). */
const ACCURACY_THRESHOLD_M = 100;

/**
 * Maximum tolerated future skew on captured_at relative to the server clock.
 * A captured_at more than this amount AHEAD of `now` is treated as implausible.
 * (5 minutes is generous but reasonable for a mobile clock.)
 */
const MAX_FUTURE_CAPTURED_AT_MS = 5 * 60 * 1_000; // 300 000 ms

// ── Types ──────────────────────────────────────────────────────────────────

export const FreshnessStatus = {
  FRESH: "FRESH",
  STALE: "STALE",
  UNKNOWN: "UNKNOWN",
  SHARING_OFF: "SHARING_OFF",
} as const;

export type FreshnessStatus =
  (typeof FreshnessStatus)[keyof typeof FreshnessStatus];

export interface LocationSampleData {
  /** Server-clock timestamp when the sample arrived at the API (authoritative). */
  receivedAt: Date;
  /** Client-reported capture time; used only for plausibility, NOT freshness. */
  capturedAt: Date;
  /** Horizontal accuracy radius in metres as reported by the device OS. */
  accuracyMeters: number;
}

export interface LocationFreshnessInput {
  /** Current server time (from the Clock port). */
  now: Date;
  /** The share session for the member whose location is being evaluated. */
  session: ShareSession;
  /** The latest accepted location sample, or null if none has been received. */
  sample: LocationSampleData | null;
}

export interface LocationFreshnessResult {
  status: FreshnessStatus;
  /** True when the sample's accuracy exceeds the threshold defined in Section 6.4. */
  accuracyLow: boolean;
}

// ── Pure computation ───────────────────────────────────────────────────────

/**
 * Computes location freshness for a single member at the given server time.
 *
 * Order of precedence:
 *   1. Session inactive → SHARING_OFF  (no further checks)
 *   2. No sample        → UNKNOWN
 *   3. captured_at implausible → UNKNOWN
 *   4. received_at age  → FRESH or STALE
 *   ACCURACY_LOW is set independently of step 4.
 */
export function computeLocationFreshness(
  input: LocationFreshnessInput
): LocationFreshnessResult {
  const { now, session, sample } = input;

  // ── 1. Session gate ──────────────────────────────────────────────────────
  if (!session.isActive(now)) {
    return { status: FreshnessStatus.SHARING_OFF, accuracyLow: false };
  }

  // ── 2. No sample yet ────────────────────────────────────────────────────
  if (sample === null) {
    return { status: FreshnessStatus.UNKNOWN, accuracyLow: false };
  }

  // ── 3. Plausibility check on captured_at ────────────────────────────────
  // captured_at that is unreasonably far in the future indicates a broken
  // client clock; we cannot trust the data at all → UNKNOWN.
  const capturedAheadMs = sample.capturedAt.getTime() - now.getTime();
  if (capturedAheadMs > MAX_FUTURE_CAPTURED_AT_MS) {
    return { status: FreshnessStatus.UNKNOWN, accuracyLow: false };
  }

  // ── 4. Freshness from server-side received_at (authoritative) ───────────
  const ageMs = now.getTime() - sample.receivedAt.getTime();
  const status: FreshnessStatus =
    ageMs <= FRESHNESS_WINDOW_MS
      ? FreshnessStatus.FRESH
      : FreshnessStatus.STALE;

  // ── ACCURACY_LOW flag (orthogonal to status) ─────────────────────────────
  const accuracyLow = sample.accuracyMeters > ACCURACY_THRESHOLD_M;

  return { status, accuracyLow };
}
