import {
  rateLimitDefaults,
  type RateLimitPolicy,
} from "./rate-limit-policies.js";

type Bucket = { count: number; expiresAt: number };

// shortcut: counters are process-local, move them to shared storage for multiple API instances.
export class RateLimiter {
  private readonly policies = new Map<
    RateLimitPolicy,
    { limit: number; windowMs: number; buckets: Map<string, Bucket> }
  >();

  constructor(env: NodeJS.ProcessEnv) {
    for (const policy of Object.keys(rateLimitDefaults) as RateLimitPolicy[]) {
      const variable = `RATE_LIMIT_${policy}`;
      const value = env[variable] ?? rateLimitDefaults[policy];
      const [limit = 0, seconds = 0] = value.split("/").map(Number);
      const windowMs = seconds * 1000;
      if (
        !/^\d+\/\d+(?![\s\S])/.test(value) ||
        !Number.isSafeInteger(limit) ||
        !Number.isSafeInteger(windowMs) ||
        limit < 1 ||
        windowMs < 1
      ) {
        throw new Error(`${variable} must be a positive LIMIT/SECONDS pair`);
      }
      this.policies.set(policy, { limit, windowMs, buckets: new Map() });
    }
  }

  /** Returns zero for an allowed attempt, or the remaining wait in seconds. */
  take(
    policy: RateLimitPolicy,
    identity: string,
    now = performance.now()
  ): number {
    const { limit, windowMs, buckets } = this.policies.get(policy)!;
    for (const [key, bucket] of buckets) {
      if (bucket.expiresAt > now) continue;
      buckets.delete(key);
    }
    const bucket = buckets.get(identity);
    if (bucket) {
      if (bucket.count === limit)
        return Math.ceil((bucket.expiresAt - now) / 1000);
      bucket.count++;
    } else {
      buckets.set(identity, { count: 1, expiresAt: now + windowMs });
    }
    return 0;
  }
}
