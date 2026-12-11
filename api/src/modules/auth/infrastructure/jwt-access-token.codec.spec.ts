import { JwtService } from "@nestjs/jwt";
import { JwtAccessTokenCodec } from "./jwt-access-token.codec.js";

describe("JWT access tokens", () => {
  const key = crypto.randomUUID();
  const signer = new JwtService({ secret: key });
  const codec = new JwtAccessTokenCodec(signer);
  const now = 1_800_000_000;
  const identity = {
    userId: crypto.randomUUID(),
    sessionId: crypto.randomUUID(),
  };
  const claims = {
    sub: identity.userId,
    sid: identity.sessionId,
    exp: now + 60,
  };

  it("identifies the Profile and session for the issued lifetime", () => {
    const token = codec.sign(identity, now, 60);
    expect(codec.verify(token, now + 59)).toEqual({
      ...identity,
      expiresAtSeconds: now + 60,
    });
    expect(codec.verify(token, now + 60)).toBeNull();
  });

  it.each([
    ["no Profile", { ...claims, sub: undefined }],
    ["no session", { ...claims, sid: undefined }],
    ["no deadline", { sub: identity.userId, sid: identity.sessionId }],
    ["an invalid session ID", { ...claims, sid: "test" }],
  ])("rejects signed tokens with %s", (_description, payload) => {
    expect(codec.verify(signer.sign(payload), now)).toBeNull();
  });

  it("rejects malformed tokens, untrusted signatures, and other algorithms", () => {
    const otherSigner = new JwtService({ secret: crypto.randomUUID() });
    for (const token of [
      "not-a-jwt",
      otherSigner.sign(claims),
      signer.sign(claims, { algorithm: "HS384" }),
    ]) {
      expect(codec.verify(token, now)).toBeNull();
    }
  });
});
