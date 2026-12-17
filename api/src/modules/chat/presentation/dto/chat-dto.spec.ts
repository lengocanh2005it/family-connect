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

  it("accepts a name-based (version 3) UUID, which the app derives for an Arrived message (F26)", async () => {
    const derived = "9f3b6c1e-2a4d-3e5f-8a7b-0c1d2e3f4a5b";
    await expect(
      validateBody({ clientMessageId: derived, body: "Arrived at School" })
    ).resolves.toEqual({ clientMessageId: derived, body: "Arrived at School" });
  });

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

describe("SendMessageDto with a LOCATION snapshot", () => {
  const location = {
    lat: 10.762622,
    lon: 106.660172,
    accuracy: 12.5,
    capturedAt: "2026-12-01T08:59:00.000Z",
  };

  it("accepts a snapshot without a body", async () => {
    await expect(
      validateBody({ clientMessageId, type: "LOCATION", location })
    ).resolves.toMatchObject({ type: "LOCATION", location });
  });

  it("accepts a capture time with an explicit offset", async () => {
    const withOffset = { ...location, capturedAt: "2026-12-01T15:59:00+07:00" };
    await expect(
      validateBody({ clientMessageId, type: "LOCATION", location: withOffset })
    ).resolves.toBeDefined();
  });

  it.each([
    ["no snapshot", {}],
    ["a latitude out of range", { location: { ...location, lat: 91 } }],
    ["a longitude out of range", { location: { ...location, lon: -181 } }],
    ["a negative accuracy", { location: { ...location, accuracy: -1 } }],
    ["a missing coordinate", { location: { ...location, lon: undefined } }],
    [
      "a capture time without a zone, which the server would read in its own",
      { location: { ...location, capturedAt: "2026-12-01T08:59:00" } },
    ],
    [
      "a capture time that is not a date",
      { location: { ...location, capturedAt: "yesterday" } },
    ],
    // ISO-8601 shapes that `new Date()` cannot read; only RFC 3339 gets in.
    ...[
      "2026-W49-2T08:59:00Z",
      "2026-12-01T08Z",
      "20261201T085900Z",
      "2026-12-01T08:59:00,5Z",
    ].map((capturedAt): [string, object] => [
      `the capture time ${capturedAt}`,
      { location: { ...location, capturedAt } },
    ]),
  ])("rejects %s", async (_case, fields) => {
    await expect(
      validateBody({ clientMessageId, type: "LOCATION", ...fields })
    ).rejects.toBeInstanceOf(BadRequestException);
  });

  it("accepts a PHOTO with a media id and rejects one without", async () => {
    const mediaId = "9f3b6c1e-2a4d-4e5f-8a7b-0c1d2e3f4a5b";
    await expect(
      validateBody({ clientMessageId, type: "PHOTO", mediaId })
    ).resolves.toEqual({ clientMessageId, type: "PHOTO", mediaId });
    await expect(
      validateBody({ clientMessageId, type: "PHOTO" })
    ).rejects.toBeInstanceOf(BadRequestException);
    await expect(
      validateBody({ clientMessageId, type: "PHOTO", mediaId: "abc" })
    ).rejects.toBeInstanceOf(BadRequestException);
  });

  it("still treats a message without a type as text", async () => {
    await expect(
      validateBody({ clientMessageId, body: "hi" })
    ).resolves.toEqual({ clientMessageId, body: "hi" });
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

describe("SendMessageDto with a HELP message (F20)", () => {
  const location = {
    lat: 10.762622,
    lon: 106.660172,
    accuracy: 12.5,
    capturedAt: "2026-12-01T08:59:00.000Z",
  };
  const help = { clientMessageId, type: "HELP", body: "Please call me" };

  it("accepts the text alone: the location is optional", async () => {
    await expect(validateBody(help)).resolves.toEqual(help);
  });

  it("accepts the text with a location snapshot", async () => {
    await expect(validateBody({ ...help, location })).resolves.toMatchObject({
      type: "HELP",
      location,
    });
  });

  it("treats a null location as no location", async () => {
    await expect(
      validateBody({ ...help, location: null })
    ).resolves.toMatchObject({ type: "HELP", body: "Please call me" });
  });

  it.each([
    ["no text", { body: undefined }],
    ["a blank text", { body: "  " }],
    [
      "a text over the limit",
      { body: "a".repeat(MESSAGE_BODY_MAX_LENGTH + 1) },
    ],
    ["a latitude out of range", { location: { ...location, lat: 91 } }],
    [
      "a capture time without a zone",
      { location: { ...location, capturedAt: "2026-12-01T08:59:00" } },
    ],
    ["a location that is not an object", { location: "here" }],
  ])("rejects %s", async (_case, fields) => {
    await expect(validateBody({ ...help, ...fields })).rejects.toBeInstanceOf(
      BadRequestException
    );
  });
});
