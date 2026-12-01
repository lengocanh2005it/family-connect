import { ExecutionContext, Injectable } from "@nestjs/common";
import { ThrottlerGuard, type ThrottlerLimitDetail } from "@nestjs/throttler";

// The library names the header Retry-After-<throttler>; clients and proxies only know Retry-After.
@Injectable()
export class RateLimitGuard extends ThrottlerGuard {
  protected override async throwThrottlingException(
    context: ExecutionContext,
    detail: ThrottlerLimitDetail
  ): Promise<void> {
    const reply = context
      .switchToHttp()
      .getResponse<{ header(name: string, value: number): unknown }>();
    reply.header("Retry-After", Math.max(1, detail.timeToBlockExpire));
    return super.throwThrottlingException(context, detail);
  }
}
