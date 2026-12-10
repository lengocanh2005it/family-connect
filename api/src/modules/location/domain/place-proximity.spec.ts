import { evaluatePlaceProximity } from "./place-proximity.js";

describe("evaluatePlaceProximity (T14)", () => {
  const place = { lat: 0, lon: 0 };

  it.each([
    { lon: 0, accuracyMeters: 101, accuracyLow: true, arrived: false },
    { lon: 0, accuracyMeters: 100, accuracyLow: false, arrived: true },
    { lon: 0.0005, accuracyMeters: 10, accuracyLow: false, arrived: true },
    { lon: 0.001, accuracyMeters: 10, accuracyLow: false, arrived: false },
  ])(
    "returns arrived=$arrived for lon=$lon and accuracy=$accuracyMeters",
    ({ lon, accuracyMeters, accuracyLow, arrived }) => {
      expect(
        evaluatePlaceProximity({ lat: 0, lon, accuracyMeters }, place, 100)
      ).toEqual({ accuracyLow, arrived });
    }
  );
});
