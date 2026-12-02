import { ValidationError } from "../../../shared/domain-error.js";
import {
  COMMENT_BODY_MAX_LENGTH,
  MOMENT_CAPTION_MAX_LENGTH,
  MOMENT_MEDIA_MAX_COUNT,
  MOMENT_PLACE_NAME_MAX_LENGTH,
  decodeCursor,
  deduplicateMediaIds,
  encodeCursor,
  normalizeCommentBody,
  normalizeOptionalText,
  validateCoordinates,
} from "./moment-rules.js";

describe("moment domain rules", () => {
  describe("normalizeOptionalText", () => {
    it("returns null for undefined, null, or whitespace-only text", () => {
      expect(normalizeOptionalText(undefined, 100, "caption")).toBeNull();
      expect(normalizeOptionalText(null, 100, "caption")).toBeNull();
      expect(normalizeOptionalText("   \t\n ", 100, "caption")).toBeNull();
    });

    it("trims valid text within the limit", () => {
      expect(
        normalizeOptionalText(
          "  Sunset in Da Lat  ",
          MOMENT_CAPTION_MAX_LENGTH,
          "caption"
        )
      ).toBe("Sunset in Da Lat");
    });

    it("rejects text exceeding the max length", () => {
      expect(() =>
        normalizeOptionalText(
          "a".repeat(MOMENT_PLACE_NAME_MAX_LENGTH + 1),
          MOMENT_PLACE_NAME_MAX_LENGTH,
          "placeName"
        )
      ).toThrow(ValidationError);
    });
  });

  describe("validateCoordinates", () => {
    it("returns null pair when both are absent", () => {
      expect(validateCoordinates(undefined, undefined)).toEqual({
        lat: null,
        lon: null,
      });
      expect(validateCoordinates(null, null)).toEqual({
        lat: null,
        lon: null,
      });
    });

    it("accepts valid lat and lon", () => {
      expect(validateCoordinates(11.9404, 108.4583)).toEqual({
        lat: 11.9404,
        lon: 108.4583,
      });
    });

    it("rejects when only one coordinate is provided", () => {
      expect(() => validateCoordinates(11.9404, null)).toThrow(ValidationError);
      expect(() => validateCoordinates(null, 108.4583)).toThrow(
        ValidationError
      );
    });

    it("rejects out-of-range coordinates", () => {
      expect(() => validateCoordinates(91, 10)).toThrow(ValidationError);
      expect(() => validateCoordinates(-91, 10)).toThrow(ValidationError);
      expect(() => validateCoordinates(10, 181)).toThrow(ValidationError);
      expect(() => validateCoordinates(10, -181)).toThrow(ValidationError);
    });
  });

  describe("deduplicateMediaIds", () => {
    it("preserves order and removes duplicates", () => {
      expect(deduplicateMediaIds(["m1", "m2", "m1", "m3"])).toEqual([
        "m1",
        "m2",
        "m3",
      ]);
    });

    it("rejects more than MOMENT_MEDIA_MAX_COUNT unique items", () => {
      const tooMany = Array.from(
        { length: MOMENT_MEDIA_MAX_COUNT + 1 },
        (_, i) => `m-${i}`
      );
      expect(() => deduplicateMediaIds(tooMany)).toThrow(ValidationError);
    });
  });

  describe("normalizeCommentBody", () => {
    it("trims and returns non-empty body", () => {
      expect(normalizeCommentBody("  Nice photo!  ")).toBe("Nice photo!");
    });

    it("rejects blank body", () => {
      expect(() => normalizeCommentBody("   ")).toThrow(ValidationError);
    });

    it("rejects body exceeding COMMENT_BODY_MAX_LENGTH", () => {
      expect(() =>
        normalizeCommentBody("x".repeat(COMMENT_BODY_MAX_LENGTH + 1))
      ).toThrow(ValidationError);
    });
  });

  describe("cursor encoding", () => {
    it("round-trips createdAt and id", () => {
      const createdAt = new Date("2026-12-02T07:00:00.000Z");
      const id = "11111111-1111-4111-8111-111111111111";
      const cursor = encodeCursor(createdAt, id);
      expect(decodeCursor(cursor)).toEqual({ createdAt, id });
    });

    it("rejects malformed cursors", () => {
      expect(() => decodeCursor("not-valid-base64")).toThrow(ValidationError);
      const badJson = Buffer.from(
        JSON.stringify({ t: "bad", id: "1" })
      ).toString("base64url");
      expect(() => decodeCursor(badJson)).toThrow(ValidationError);
      const nonUuidId = Buffer.from(
        JSON.stringify({ t: "2026-12-02T10:00:00.000Z", id: "invalid" })
      ).toString("base64url");
      expect(() => decodeCursor(nonUuidId)).toThrow(ValidationError);
    });
  });
});
