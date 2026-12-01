import {
  MAX_ACCURACY_M,
  MAX_DISTANCE_M,
  verifyCheckin,
} from "./checkin-verification.js";

// Synthetic coordinates. 0.001° of latitude is about 111 m.
const PLACE = { lat: 10.5, lon: 106.5 };
const NOW = new Date("2026-12-09T08:00:00.000Z");
const fix = (overrides: object = {}) => ({
  lat: 10.5005,
  lon: 106.5,
  accuracy: 20,
  capturedAt: new Date(NOW.getTime() - 30_000),
  ...overrides,
});

describe("verifyCheckin (F09)", () => {
  it("is VERIFIED for a recent, accurate fix near the place", () => {
    expect(verifyCheckin(PLACE, fix(), NOW)).toBe("VERIFIED");
  });

  it.each([
    ["no fix (location not granted)", undefined],
    ["a fix too far away", fix({ lat: 10.502 })],
    ["a coarse fix", fix({ accuracy: MAX_ACCURACY_M + 1 })],
    ["an old fix", fix({ capturedAt: new Date(NOW.getTime() - 3 * 60_000) })],
    [
      "a fix from the future",
      fix({ capturedAt: new Date(NOW.getTime() + 60_000) }),
    ],
  ])("is UNVERIFIED with %s", (_case, submitted) => {
    expect(verifyCheckin(PLACE, submitted, NOW)).toBe("UNVERIFIED");
  });

  it("measures distance on the sphere, also across the antimeridian", () => {
    const east = { lat: 0, lon: 179.9995 };
    const west = fix({ lat: 0, lon: -179.9995 }); // about 111 m apart
    expect(MAX_DISTANCE_M).toBeGreaterThan(111);
    expect(verifyCheckin(east, west, NOW)).toBe("VERIFIED");
  });
});
