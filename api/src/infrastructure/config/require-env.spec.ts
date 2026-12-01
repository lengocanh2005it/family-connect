import { requireSecret } from "./require-env.js";

describe("requireSecret", () => {
  const name = "TEST_SIGNING_SECRET";
  afterEach(() => {
    delete process.env[name];
  });

  it("refuses a missing secret", () => {
    expect(() => requireSecret(name)).toThrow(`${name} is not set`);
  });

  it("refuses a secret shorter than 32 bytes without echoing it", () => {
    process.env[name] = "short-but-not-empty";
    expect(() => requireSecret(name)).toThrow(
      `${name} must be at least 32 bytes`
    );
    expect(() => requireSecret(name)).not.toThrow(/short-but-not-empty/);
  });

  it("counts bytes, not characters", () => {
    process.env[name] = "é".repeat(16); // 16 characters, 32 bytes in UTF-8
    expect(requireSecret(name)).toBe("é".repeat(16));
  });

  it("returns a long enough secret", () => {
    const secret = "x".repeat(32);
    process.env[name] = secret;
    expect(requireSecret(name)).toBe(secret);
  });
});
