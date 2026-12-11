import { canViewPlace, verifyCheckin } from "./saved-place.js";

it.each([
  ["PRIVATE", "creator", true],
  ["PRIVATE", "other-member", false],
  ["SHARED", "other-member", true],
] as const)(
  "%s place viewed by %s returns %s",
  (visibility, viewer, expected) => {
    expect(canViewPlace({ visibility, createdBy: "creator" }, viewer)).toBe(
      expected
    );
  }
);

it.each([
  [{ lat: 0, lon: 0.0005, accuracy: 100 }, "VERIFIED"],
  [{ lat: 0, lon: 0.001, accuracy: 5 }, "UNVERIFIED"],
  [{ lat: 0, lon: 0, accuracy: 101 }, "UNVERIFIED"],
  [{ lat: 0, lon: 0 }, "UNVERIFIED"],
  [{}, "UNVERIFIED"],
] as const)("classifies fix %j as %s", (fix, expected) => {
  expect(verifyCheckin(fix, { lat: 0, lon: 0, radius: 100 })).toBe(expected);
});
