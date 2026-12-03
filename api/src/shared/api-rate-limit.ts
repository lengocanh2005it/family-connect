import { ApiResponse } from "@nestjs/swagger";
import { ErrorResponseDto } from "./error-response.dto.js";
import {
  rateLimitDefaults,
  type RateLimitPolicy,
} from "./rate-limit-policies.js";

export function ApiRateLimit(...policies: RateLimitPolicy[]) {
  const defaults = policies.map(
    (policy) => `RATE_LIMIT_${policy}=${rateLimitDefaults[policy]}`
  );
  return ApiResponse({
    status: 429,
    description: `TOO_MANY_REQUESTS. Configurable defaults (requests/seconds) are ${defaults.join(", ")}.`,
    type: ErrorResponseDto,
    headers: {
      "Retry-After": {
        description: "Whole seconds until all blocking limits have expired.",
        schema: { type: "integer", minimum: 1 },
      },
    },
  });
}
