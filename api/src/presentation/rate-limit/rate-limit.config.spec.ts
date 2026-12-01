import {
  RATE_LIMIT_DEFAULTS,
  parseTrustProxy,
  readRateLimits,
} from "./rate-limit.config.js";

describe("readRateLimits", () => {
  it("uses the defaults when nothing is set", () => {
    expect(readRateLimits({})).toEqual(RATE_LIMIT_DEFAULTS);
  });

  it("reads LIMIT/SECONDS from the policy's variable", () => {
    const limits = readRateLimits({ RATE_LIMIT_LOGIN_EMAIL: " 3/30 " });
    expect(limits["login-email"]).toEqual({ limit: 3, ttlMs: 30_000 });
    expect(limits["login-ip"]).toEqual(RATE_LIMIT_DEFAULTS["login-ip"]);
  });

  it.each(["", "3", "0/60", "3/0", "-1/60", "1.5/60", "abc/60", "3/60/1"])(
    "rejects %j at startup",
    (value) => {
      expect(() => readRateLimits({ RATE_LIMIT_REGISTER_IP: value })).toThrow(
        "RATE_LIMIT_REGISTER_IP"
      );
    }
  );
});

describe("parseTrustProxy", () => {
  it("trusts no proxy by default, so X-Forwarded-For is ignored", () => {
    expect(parseTrustProxy(undefined)).toBe(false);
    expect(parseTrustProxy("")).toBe(false);
  });

  it("accepts proxy addresses and CIDR ranges", () => {
    expect(parseTrustProxy("172.30.0.0/16, 10.0.0.2,::1")).toEqual([
      "172.30.0.0/16",
      "10.0.0.2",
      "::1",
    ]);
  });

  it.each(["true", "*", "caddy", "10.0.0.0/99", "1"])(
    "rejects %j, which would trust a spoofed client address",
    (value) => {
      expect(() => parseTrustProxy(value)).toThrow("TRUST_PROXY");
    }
  );
});
