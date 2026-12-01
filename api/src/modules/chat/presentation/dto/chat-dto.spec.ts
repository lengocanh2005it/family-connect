import { BadRequestException, ValidationPipe } from "@nestjs/common";
import { ListMessagesQueryDto } from "./list-messages-query.dto.js";
import { MESSAGE_BODY_MAX_LENGTH, SendMessageDto } from "./send-message.dto.js";

// Same options as main.ts, so these tests pin the contract the API enforces.
const pipe = new ValidationPipe({ whitelist: true, transform: true });

const validateBody = (value: unknown) =>
  pipe.transform(value, { type: "body", metatype: SendMessageDto });

const validateQuery = (value: unknown) =>
  pipe.transform(value, { type: "query", metatype: ListMessagesQueryDto });

const clientMessageId = "0b6f1c3e-7d2a-4f5b-9c8d-1e2f3a4b5c6d";

describe("SendMessageDto", () => {
  it.each(["Dinner at 7?", "a".repeat(MESSAGE_BODY_MAX_LENGTH)])(
    "accepts a body like %#",
    async (body) => {
      await expect(validateBody({ clientMessageId, body })).resolves.toEqual({
        clientMessageId,
        body,
      });
    }
  );

  it("strips a forged sender instead of trusting it", async () => {
    const result = await validateBody({
      clientMessageId,
      body: "hi",
      senderId: "11111111-1111-4111-8111-111111111111",
    });

    expect(result).not.toHaveProperty("senderId");
  });

  it.each([
    ["no clientMessageId", { body: "hi" }],
    ["a non-UUID clientMessageId", { clientMessageId: "abc", body: "hi" }],
    ["no body", { clientMessageId }],
    ["a blank body", { clientMessageId, body: "   " }],
    [
      "a body over the limit",
      { clientMessageId, body: "a".repeat(MESSAGE_BODY_MAX_LENGTH + 1) },
    ],
  ])("rejects %s", async (_case, value) => {
    await expect(validateBody(value)).rejects.toBeInstanceOf(
      BadRequestException
    );
  });
});

describe("SendMessageDto with a type (F18)", () => {
  // Synthetic coordinates only.
  const location = {
    lat: 12.5,
    lon: 100.25,
    accuracy: 15,
    capturedAt: "2026-12-01T08:59:00.000Z",
  };
  const mediaId = "7c9e6679-7425-40de-944b-e07fc1f90ae7";

  it("accepts an explicit TEXT type", async () => {
    await expect(
      validateBody({ clientMessageId, type: "TEXT", body: "hi" })
    ).resolves.toEqual({ clientMessageId, type: "TEXT", body: "hi" });
  });

  it.each([
    ["the edges of the map", { ...location, lat: -90, lon: 180 }],
    ["a perfect fix", { ...location, accuracy: 0 }],
    [
      "an offset capture time",
      { ...location, capturedAt: "2026-12-01T15:59:00+07:00" },
    ],
  ])("accepts a location snapshot at %s", async (_case, snapshot) => {
    const result = (await validateBody({
      clientMessageId,
      type: "LOCATION",
      location: snapshot,
    })) as SendMessageDto;

    expect(result.location).toEqual(snapshot);
    expect(result.body).toBeUndefined();
  });

  it("does not need a body for a location", async () => {
    await expect(
      validateBody({ clientMessageId, type: "LOCATION", location })
    ).resolves.toBeInstanceOf(SendMessageDto);
  });

  it.each([
    ["no location", {}],
    ["a latitude above 90", { location: { ...location, lat: 90.0001 } }],
    ["a latitude below -90", { location: { ...location, lat: -91 } }],
    ["a longitude above 180", { location: { ...location, lon: 180.5 } }],
    ["a negative accuracy", { location: { ...location, accuracy: -1 } }],
    ["a string latitude", { location: { ...location, lat: "12.5" } }],
    ["a missing longitude", { location: { ...location, lon: undefined } }],
    [
      "an impossible date",
      { location: { ...location, capturedAt: "2026-02-30T00:00:00Z" } },
    ],
    [
      "a capture time that is not a date",
      { location: { ...location, capturedAt: "yesterday" } },
    ],
    [
      "a capture time without a zone",
      { location: { ...location, capturedAt: "2026-12-01T08:59:00" } },
    ],
    [
      "a capture date without a time",
      { location: { ...location, capturedAt: "2026-12-01" } },
    ],
    ["a location that is not an object", { location: "12.5,100.25" }],
  ])("rejects a LOCATION message with %s", async (_case, extra) => {
    await expect(
      validateBody({ clientMessageId, type: "LOCATION", ...extra })
    ).rejects.toBeInstanceOf(BadRequestException);
  });

  it("accepts a PHOTO with a media id", async () => {
    await expect(
      validateBody({ clientMessageId, type: "PHOTO", mediaId })
    ).resolves.toEqual({ clientMessageId, type: "PHOTO", mediaId });
  });

  it.each([
    ["no media id", { type: "PHOTO" }],
    ["a media id that is not a UUID", { type: "PHOTO", mediaId: "x" }],
    ["an unknown type", { type: "VIDEO", body: "hi" }],
    ["a TEXT type without a body", { type: "TEXT" }],
  ])("rejects %s", async (_case, value) => {
    await expect(
      validateBody({ clientMessageId, ...value })
    ).rejects.toBeInstanceOf(BadRequestException);
  });
});

describe("ListMessagesQueryDto", () => {
  it("allows the first page without a cursor or limit", async () => {
    await expect(validateQuery({})).resolves.toEqual({});
  });

  it("parses the limit from the query string", async () => {
    await expect(
      validateQuery({ cursor: "opaque", limit: "50" })
    ).resolves.toEqual({ cursor: "opaque", limit: 50 });
  });

  it.each(["0", "101", "2.5", "ten"])("rejects limit=%s", async (limit) => {
    await expect(validateQuery({ limit })).rejects.toBeInstanceOf(
      BadRequestException
    );
  });
});
