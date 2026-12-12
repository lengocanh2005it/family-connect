import { BadRequestException, ValidationPipe } from "@nestjs/common";
import { SetReactionDto } from "./reaction.dto.js";

const pipe = new ValidationPipe({ whitelist: true, transform: true });
const asBody = { type: "body" as const, metatype: SetReactionDto };

describe("SetReactionDto validation (W3-H6)", () => {
  it.each(["LIKE", "LOVE", "HAHA", "WOW", "SAD"])(
    "accepts %s",
    async (type) => {
      await expect(pipe.transform({ type }, asBody)).resolves.toEqual({ type });
    }
  );

  it.each([
    ["a missing type", {}],
    ["an unknown type", { type: "ANGRY" }],
    ["a lowercase type", { type: "like" }],
    ["a non-string type", { type: 1 }],
    ["a null type", { type: null }],
  ])("rejects %s", async (_label, body) => {
    await expect(pipe.transform(body, asBody)).rejects.toBeInstanceOf(
      BadRequestException
    );
  });

  it("strips a forged userId", async () => {
    const result = await pipe.transform(
      { type: "LIKE", userId: "someone-else" },
      asBody
    );
    expect(result).not.toHaveProperty("userId");
  });
});
