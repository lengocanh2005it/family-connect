import { JwtService } from "@nestjs/jwt";
import { WsAuthenticator } from "./ws-authenticator.js";

const SECRET = "test-secret-not-real";

describe("WsAuthenticator", () => {
  const signer = new JwtService({ secret: SECRET });
  const authenticator = new WsAuthenticator(new JwtService({ secret: SECRET }));

  it("returns the user id from a valid bearer token", async () => {
    const token = await signer.signAsync({ sub: "user-1" });
    expect(await authenticator.authenticate(`Bearer ${token}`)).toEqual({
      userId: "user-1",
    });
  });

  it.each([
    ["no header", undefined],
    ["an empty header", ""],
    ["a non-bearer scheme", "Basic abc"],
    ["a malformed token", "Bearer not-a-jwt"],
  ])("rejects %s", async (_label, header) => {
    expect(await authenticator.authenticate(header)).toBeNull();
  });

  it("rejects a token signed with another secret", async () => {
    const forged = await new JwtService({ secret: "other-secret" }).signAsync({
      sub: "user-1",
    });
    expect(await authenticator.authenticate(`Bearer ${forged}`)).toBeNull();
  });

  it("rejects an expired token", async () => {
    const expired = await signer.signAsync({
      sub: "user-1",
      exp: Math.floor(Date.now() / 1000) - 60,
    });
    expect(await authenticator.authenticate(`Bearer ${expired}`)).toBeNull();
  });

  it("rejects a token without a subject", async () => {
    const token = await signer.signAsync({ role: "x" });
    expect(await authenticator.authenticate(`Bearer ${token}`)).toBeNull();
  });

  it("rejects an unsigned (alg none) token", async () => {
    const b64 = (o: object) =>
      Buffer.from(JSON.stringify(o)).toString("base64url");
    const unsigned = `${b64({ alg: "none", typ: "JWT" })}.${b64({ sub: "user-1" })}.`;
    expect(await authenticator.authenticate(`Bearer ${unsigned}`)).toBeNull();
  });

  it("fails closed when no secret is configured", async () => {
    const token = await signer.signAsync({ sub: "user-1" });
    const unconfigured = new WsAuthenticator(new JwtService({}));
    expect(await unconfigured.authenticate(`Bearer ${token}`)).toBeNull();
  });
});
