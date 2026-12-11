import {
  CanActivate,
  ExecutionContext,
  Injectable,
  mixin,
  type Type,
} from "@nestjs/common";
import type { FastifyRequest } from "fastify";
import { clientIpKey } from "./client-ip.js";
import { normalizeEmail } from "./normalize-email.js";
import type { RateLimitPolicy } from "./rate-limit-policies.js";
import { RateLimiter } from "./rate-limiter.js";

export class RateLimitExceeded extends Error {
  constructor(readonly retryAfter: number) {
    super("Too many requests");
  }
}

export function rateLimitGuard(
  ...policies: RateLimitPolicy[]
): Type<CanActivate> {
  @Injectable()
  class RateLimitGuard implements CanActivate {
    constructor(private readonly limiter: RateLimiter) {}

    canActivate(context: ExecutionContext): boolean {
      const request = context
        .switchToHttp()
        .getRequest<FastifyRequest & { userId?: string }>();
      const now = performance.now();
      let retryAfter = 0;
      for (const policy of policies) {
        const key = identityKey(policy, request);
        if (key !== undefined) {
          retryAfter = Math.max(
            retryAfter,
            this.limiter.take(policy, key, now)
          );
        }
      }
      if (retryAfter > 0) throw new RateLimitExceeded(retryAfter);
      return true;
    }
  }

  return mixin(RateLimitGuard);
}

function identityKey(
  policy: RateLimitPolicy,
  request: FastifyRequest & { userId?: string }
) {
  if (
    policy === "INVITE_CLAIM_PROFILE" ||
    policy === "INVITE_CREATE_PROFILE" ||
    policy === "INVITE_PREVIEW_PROFILE"
  )
    return request.userId;
  if (policy !== "LOGIN_EMAIL") return clientIpKey(request.ip);
  const email = (request.body as { email?: unknown } | undefined)?.email;
  if (typeof email === "string") {
    return normalizeEmail(email);
  }
}
