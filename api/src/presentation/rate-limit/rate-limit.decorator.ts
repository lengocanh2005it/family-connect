import { applyDecorators, UseGuards } from "@nestjs/common";
import { SkipThrottle } from "@nestjs/throttler";
import { ApiResponse, getSchemaPath } from "@nestjs/swagger";
import { ErrorResponseDto } from "../../shared/error-response.dto.js";
import {
  RATE_LIMIT_DEFAULTS,
  RATE_LIMIT_POLICIES,
  rateLimitVariable,
  type RateLimitPolicy,
} from "./rate-limit.config.js";
import { RateLimitGuard } from "./rate-limit.guard.js";

const KEYS: Record<RateLimitPolicy, string> = {
  "login-ip": "client IP",
  "login-email": "normalized email",
  "register-ip": "client IP",
  "claim-ip": "client IP",
  "claim-user": "signed-in Profile",
};

function describe(policy: RateLimitPolicy): string {
  const { limit, ttlMs } = RATE_LIMIT_DEFAULTS[policy];
  return `per ${KEYS[policy]}: ${rateLimitVariable(policy)}, default ${limit}/${ttlMs / 1000} (requests/seconds)`;
}

// Applies the named limits to one route and documents its 429 response.
// Requires RateLimitModule (global ThrottlerModule) in the application.
export function RateLimit(...policies: RateLimitPolicy[]) {
  const skipped = RATE_LIMIT_POLICIES.filter(
    (name) => !policies.includes(name)
  );
  return applyDecorators(
    SkipThrottle(Object.fromEntries(skipped.map((name) => [name, true]))),
    UseGuards(RateLimitGuard),
    ApiResponse({
      status: 429,
      description: `Too many attempts. Wait for Retry-After seconds, then try again. Limits, configurable through environment variables: ${policies.map(describe).join("; ")}.`,
      headers: {
        "Retry-After": {
          description: "Seconds until the next attempt can succeed.",
          schema: { type: "integer", minimum: 1 },
        },
      },
      content: {
        "application/json": {
          schema: { $ref: getSchemaPath(ErrorResponseDto) },
          example: { code: "TOO_MANY_REQUESTS", message: "Too many requests" },
        },
      },
    })
  );
}
