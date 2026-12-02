import {
  rateLimitDefaults,
  type RateLimitPolicy,
} from "./rate-limit-policies.js";

type Bucket = { count: number; expiresAt: number };
type Expiration = { key: string; expiresAt: number };

const MAX_BUCKETS = 10_000;

// shortcut: counters are process-local, move them to shared storage for multiple API instances.
export class RateLimiter {
  private readonly policies = new Map<
    RateLimitPolicy,
    {
      limit: number;
      windowMs: number;
      buckets: Map<string, Bucket>;
      expirations: Expiration[];
      expirationOffset: number;
    }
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
      this.policies.set(policy, {
        limit,
        windowMs,
        buckets: new Map(),
        expirations: [],
        expirationOffset: 0,
      });
    }
  }

  /** Returns zero for an allowed attempt, or the remaining wait in seconds. */
  take(
    policy: RateLimitPolicy,
    identity: string,
    now = performance.now()
  ): number {
    const state = this.policies.get(policy)!;
    this.expire(state, now);
    const bucket = state.buckets.get(identity);
    if (bucket) {
      if (bucket.count === state.limit)
        return Math.ceil((bucket.expiresAt - now) / 1000);
      bucket.count++;
      return 0;
    }
    if (state.buckets.size >= MAX_BUCKETS) this.expireOldest(state);
    const expiresAt = now + state.windowMs;
    state.buckets.set(identity, { count: 1, expiresAt });
    state.expirations.push({ key: identity, expiresAt });
    return 0;
  }

  private expire(
    state: {
      buckets: Map<string, Bucket>;
      expirations: Expiration[];
      expirationOffset: number;
    },
    now: number
  ) {
    while (state.expirations[state.expirationOffset]?.expiresAt <= now) {
      const expiration = state.expirations[state.expirationOffset++];
      const bucket = state.buckets.get(expiration.key);
      if (bucket?.expiresAt === expiration.expiresAt) {
        state.buckets.delete(expiration.key);
      }
    }
    if (
      state.expirationOffset > 1024 &&
      state.expirationOffset * 2 >= state.expirations.length
    ) {
      state.expirations = state.expirations.slice(state.expirationOffset);
      state.expirationOffset = 0;
    }
  }

  private expireOldest(state: {
    buckets: Map<string, Bucket>;
    expirations: Expiration[];
    expirationOffset: number;
  }) {
    while (state.expirationOffset < state.expirations.length) {
      const expiration = state.expirations[state.expirationOffset++];
      const bucket = state.buckets.get(expiration.key);
      if (bucket?.expiresAt === expiration.expiresAt) {
        state.buckets.delete(expiration.key);
        return;
      }
    }
    const oldest = state.buckets.keys().next().value;
    if (oldest !== undefined) state.buckets.delete(oldest);
  }
}
