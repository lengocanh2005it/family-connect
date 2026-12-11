import { evaluatePlaceProximity } from "./place-proximity.js";

export const PLACE_VISIBILITIES = ["PRIVATE", "SHARED"] as const;
export type PlaceVisibility = (typeof PLACE_VISIBILITIES)[number];
export const CHECKIN_TYPES = ["IN", "OUT"] as const;
export type CheckinType = (typeof CHECKIN_TYPES)[number];

export function canViewPlace(
  place: { visibility: PlaceVisibility; createdBy: string },
  viewer: string
): boolean {
  return place.visibility === "SHARED" || place.createdBy === viewer;
}

export function verifyCheckin(
  fix: { lat?: number; lon?: number; accuracy?: number },
  place: { lat: number; lon: number; radius: number }
): "VERIFIED" | "UNVERIFIED" {
  const { lat, lon, accuracy } = fix;
  if (lat === undefined || lon === undefined || accuracy === undefined) {
    return "UNVERIFIED";
  }
  return evaluatePlaceProximity(
    { lat, lon, accuracyMeters: accuracy },
    place,
    place.radius
  ).arrived
    ? "VERIFIED"
    : "UNVERIFIED";
}
