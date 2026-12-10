interface Coordinates {
  lat: number;
  lon: number;
}

export function isLowAccuracy(accuracyMeters: number): boolean {
  return accuracyMeters > 100;
}

/** The caller supplies the arrival radius in metres. */
export function evaluatePlaceProximity(
  fix: Coordinates & { accuracyMeters: number },
  place: Coordinates,
  radiusMeters: number
): { accuracyLow: boolean; arrived: boolean } {
  if (isLowAccuracy(fix.accuracyMeters)) {
    return { accuracyLow: true, arrived: false };
  }

  const radians = Math.PI / 180;
  const latitudeDelta = (place.lat - fix.lat) * radians;
  const longitudeDelta = (place.lon - fix.lon) * radians;
  const haversine =
    Math.sin(latitudeDelta / 2) ** 2 +
    Math.cos(fix.lat * radians) *
      Math.cos(place.lat * radians) *
      Math.sin(longitudeDelta / 2) ** 2;
  const distanceMeters =
    2 * 6_371_000 * Math.asin(Math.sqrt(Math.min(1, haversine)));

  return {
    accuracyLow: false,
    arrived:
      Number.isFinite(fix.accuracyMeters) &&
      fix.accuracyMeters >= 0 &&
      Number.isFinite(radiusMeters) &&
      distanceMeters <= radiusMeters,
  };
}
