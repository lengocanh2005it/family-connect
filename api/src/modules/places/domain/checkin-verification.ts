export type CheckinVerification = "VERIFIED" | "UNVERIFIED";

export type Point = { lat: number; lon: number };
export type SubmittedFix = Point & { accuracy: number; capturedAt: Date };

/** The fix must be inside this distance of the saved place. */
export const MAX_DISTANCE_M = 150;
/** A fix coarser than this (for example Approximate location) cannot verify. */
export const MAX_ACCURACY_M = 50;
/** The fix must be this recent by the server clock. */
export const MAX_FIX_AGE_MS = 2 * 60_000;
/** Tolerated phone clock skew ahead of the server. */
export const MAX_FUTURE_SKEW_MS = 30_000;

const EARTH_RADIUS_M = 6_371_000;
const rad = (degrees: number) => (degrees * Math.PI) / 180;

export function distanceM(a: Point, b: Point): number {
  const dLat = rad(b.lat - a.lat);
  const dLon = rad(b.lon - a.lon);
  const h =
    Math.sin(dLat / 2) ** 2 +
    Math.cos(rad(a.lat)) * Math.cos(rad(b.lat)) * Math.sin(dLon / 2) ** 2;
  return 2 * EARTH_RADIUS_M * Math.asin(Math.min(1, Math.sqrt(h)));
}

/**
 * F09: a manual check-in is VERIFIED only when the server's own check of the
 * submitted fix passes. Anything else, including no fix at all, is UNVERIFIED.
 * The client never chooses the result.
 */
export function verifyCheckin(
  place: Point,
  fix: SubmittedFix | undefined,
  now: Date
): CheckinVerification {
  if (fix === undefined) return "UNVERIFIED";
  const age = now.getTime() - fix.capturedAt.getTime();
  const fresh = age <= MAX_FIX_AGE_MS && age >= -MAX_FUTURE_SKEW_MS;
  const accurate = fix.accuracy <= MAX_ACCURACY_M;
  const near = distanceM(place, fix) <= MAX_DISTANCE_M;
  return fresh && accurate && near ? "VERIFIED" : "UNVERIFIED";
}
