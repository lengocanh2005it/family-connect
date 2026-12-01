import { isIP } from "node:net";

// One named throttler per policy. A route opts into the policies it needs with @RateLimit(...).
export const RATE_LIMIT_POLICIES = [
  "login-ip",
  "login-email",
  "register-ip",
  "claim-ip",
  "claim-user",
] as const;
export type RateLimitPolicy = (typeof RATE_LIMIT_POLICIES)[number];
export type RateLimit = { limit: number; ttlMs: number };

// Defaults leave room for a family logging in or joining from one home network.
export const RATE_LIMIT_DEFAULTS: Record<RateLimitPolicy, RateLimit> = {
  "login-ip": { limit: 20, ttlMs: 300_000 },
  "login-email": { limit: 10, ttlMs: 900_000 },
  "register-ip": { limit: 10, ttlMs: 3_600_000 },
  "claim-ip": { limit: 20, ttlMs: 900_000 },
  "claim-user": { limit: 10, ttlMs: 900_000 },
};

// "login-email" is read from RATE_LIMIT_LOGIN_EMAIL.
export const rateLimitVariable = (policy: RateLimitPolicy) =>
  `RATE_LIMIT_${policy.toUpperCase().replace("-", "_")}`;

// Each variable is "LIMIT/SECONDS", for example RATE_LIMIT_LOGIN_IP=20/300.
export function readRateLimits(
  env: Record<string, string | undefined>
): Record<RateLimitPolicy, RateLimit> {
  const limits = { ...RATE_LIMIT_DEFAULTS };
  for (const policy of RATE_LIMIT_POLICIES) {
    const name = rateLimitVariable(policy);
    const value = env[name];
    if (value === undefined) continue;
    const match = /^\s*([1-9]\d*)\/([1-9]\d*)\s*$/.exec(value);
    if (!match) {
      throw new Error(`${name} must be LIMIT/SECONDS, for example 20/300`);
    }
    limits[policy] = {
      limit: Number(match[1]),
      ttlMs: Number(match[2]) * 1000,
    };
  }
  return limits;
}

// Fastify `trustProxy`. Unset means the socket address is the client IP and X-Forwarded-For is ignored.
// Set it to Caddy's address or the compose network's CIDR. "true" or a hop count would trust a
// forged X-Forwarded-For from anyone who reaches the API port directly, so they are rejected.
export function parseTrustProxy(value: string | undefined): false | string[] {
  if (!value?.trim()) return false;
  const entries = value.split(",").map((entry) => entry.trim());
  for (const entry of entries) {
    const [address, prefix, ...rest] = entry.split("/");
    const version = isIP(address ?? "");
    const maxPrefix = version === 6 ? 128 : 32;
    const validPrefix =
      prefix === undefined ||
      (/^\d+$/.test(prefix) && Number(prefix) <= maxPrefix);
    if (!version || !validPrefix || rest.length > 0) {
      throw new Error(
        `TRUST_PROXY must be a comma-separated list of proxy IPs or CIDR ranges, got "${entry}"`
      );
    }
  }
  return entries;
}
