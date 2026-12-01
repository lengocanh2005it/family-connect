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
