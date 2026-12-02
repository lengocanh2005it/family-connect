import { Global, Module } from "@nestjs/common";
import { Clock, SystemClock } from "./clock.js";
import { IdGenerator, UuidGenerator } from "./id-generator.js";
import { RateLimiter } from "./rate-limiter.js";

@Global()
@Module({
  providers: [
    { provide: RateLimiter, useFactory: () => new RateLimiter(process.env) },
    { provide: Clock, useClass: SystemClock },
    { provide: IdGenerator, useClass: UuidGenerator },
  ],
  exports: [Clock, IdGenerator, RateLimiter],
})
export class SharedModule {}
