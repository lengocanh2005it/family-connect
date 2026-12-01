import { toWireHint, type Hint } from "./hint.js";

const familyId = "0b8f3b4e-7a52-4b8e-9a51-2f3c4d5e6f70";
const otherId = "1c9a4c5f-8b63-4c9f-8b62-3a4d5e6f7a81";
const occurredAt = new Date("2026-12-02T08:30:00.000Z");

describe("toWireHint", () => {
  it.each<[Hint, Record<string, string>]>([
    [
      {
        type: "message.created",
        familyId,
        conversationId: otherId,
        messageId: familyId,
        occurredAt,
      },
      { familyId, conversationId: otherId, messageId: familyId },
    ],
    [
      { type: "location.updated", familyId, profileId: otherId, occurredAt },
      { familyId, profileId: otherId },
    ],
    [
      { type: "moment.created", familyId, momentId: otherId, occurredAt },
      { familyId, momentId: otherId },
    ],
    [
      { type: "notification.created", notificationId: otherId, occurredAt },
      { notificationId: otherId },
    ],
  ])("serializes a hint to its ids and an ISO time", (hint, ids) => {
    expect(toWireHint(hint)).toEqual({
      type: hint.type,
      ...ids,
      occurredAt: "2026-12-02T08:30:00.000Z",
    });
  });

  it("drops fields that are not part of the contract", () => {
    const leaky = {
      type: "message.created",
      familyId,
      conversationId: otherId,
      messageId: familyId,
      occurredAt,
      body: "a private message",
    } as Hint;

    expect(toWireHint(leaky)).not.toHaveProperty("body");
  });

  it("refuses an id that is not a UUID, so text cannot ride in an id field", () => {
    const hint: Hint = {
      type: "moment.created",
      familyId,
      momentId: "a private caption",
      occurredAt,
    };

    expect(() => toWireHint(hint)).toThrow("momentId");
  });
});
