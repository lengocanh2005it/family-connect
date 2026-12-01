import { type ExecutionContext, Module } from "@nestjs/common";
import { ThrottlerModule, type ThrottlerOptions } from "@nestjs/throttler";
import {
  RATE_LIMIT_POLICIES,
  readRateLimits,
  type RateLimitPolicy,
} from "./rate-limit.config.js";

type TrackedRequest = { body?: { email?: unknown }; userId?: unknown };

const request = (context: ExecutionContext) =>
  context.switchToHttp().getRequest<TrackedRequest>();

// Policies keyed by something other than the client IP. The library hashes the tracker into the key.
const trackers: Partial<Record<RateLimitPolicy, Partial<ThrottlerOptions>>> = {
  "login-email": {
    skipIf: (context) => typeof request(context).body?.email !== "string",
    // Same normalization as LoginRequestDto, so case and spaces do not reset the count.
    getTracker: (req) =>
      String((req as TrackedRequest).body?.email)
        .trim()
        .toLowerCase(),
  },
  "claim-user": {
    // JwtAuthGuard runs before this guard and sets userId.
    skipIf: (context) => typeof request(context).userId !== "string",
    getTracker: (req) => String((req as TrackedRequest).userId),
  },
};

// Counters live in memory: the MVP runs one API container behind Caddy (docs/srs/10-work-plan.md 11.2).
// A restart resets them; more than one instance would need shared storage.
@Module({
  imports: [
    ThrottlerModule.forRootAsync({
      useFactory: () => {
        const limits = readRateLimits(process.env);
        return {
          setHeaders: false,
          throttlers: RATE_LIMIT_POLICIES.map((name) => ({
            name,
            limit: limits[name].limit,
            ttl: limits[name].ttlMs,
            ...trackers[name],
          })),
        };
      },
    }),
  ],
})
export class RateLimitModule {}
