import { UuidGenerator } from "./id-generator.js";

describe("UuidGenerator", () => {
  const generator = new UuidGenerator();

  it("generates a valid UUID v4", () => {
    expect(generator.next()).toMatch(
      /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i
    );
  });

  it("generates unique ids", () => {
    const ids = new Set(Array.from({ length: 10 }, () => generator.next()));
    expect(ids.size).toBe(10);
  });
});
