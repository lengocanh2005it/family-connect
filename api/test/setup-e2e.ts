// @nestjs/throttler is CommonJS and require()s the ESM-only @nestjs/common and @nestjs/core.
// Node allows that, but Jest's ESM runtime reports a require(esm) cycle unless both are
// evaluated before the test file's import graph.
import "@nestjs/common";
import "@nestjs/core";

// Suites that sign up many Profiles from 127.0.0.1 must not hit the production defaults.
// test/rate-limit.e2e-spec.ts sets its own small limits.
for (const name of [
  "RATE_LIMIT_LOGIN_IP",
  "RATE_LIMIT_LOGIN_EMAIL",
  "RATE_LIMIT_REGISTER_IP",
  "RATE_LIMIT_CLAIM_IP",
  "RATE_LIMIT_CLAIM_USER",
]) {
  process.env[name] ??= "10000/60";
}
