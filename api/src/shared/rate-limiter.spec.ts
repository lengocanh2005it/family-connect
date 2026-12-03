import { RateLimiter } from "./rate-limiter.js";

it("starts the window on the first attempt and leaves it fixed on retries", () => {
  const limiter = new RateLimiter({ RATE_LIMIT_LOGIN_IP: "2/3" });
  const take = (time: number, ip = "192.0.2.1") =>
    limiter.take("LOGIN_IP", ip, time);
  expect(take(100)).toBe(0);
  expect(take(1100)).toBe(0);
  expect(take(1100)).toBe(2);
  expect(take(2501)).toBe(1);
  expect(take(2501, "192.0.2.2")).toBe(0);
  expect(take(3100)).toBe(0);
});

it("expires buckets incrementally and preserves active identities at capacity", () => {
  const limiter = new RateLimiter({ RATE_LIMIT_LOGIN_IP: "1/60" });
  for (let index = 0; index < 10_100; index++) {
    limiter.take("LOGIN_IP", `192.0.2.${index}`, 100);
  }
  const state = (
    limiter as unknown as {
      policies: Map<string, { buckets: Map<string, unknown> }>;
    }
  ).policies.get("LOGIN_IP")!;
  expect(state.buckets.size).toBe(10_000);
  expect(limiter.take("LOGIN_IP", "192.0.2.10_000", 101)).toBe(60);
  expect(limiter.take("LOGIN_IP", "192.0.2.1", 101)).toBe(60);
  expect(state.buckets.size).toBe(10_000);
  limiter.take("LOGIN_IP", "192.0.2.1", 60_100);
  expect(state.buckets.size).toBe(1);
});

it.each(["", "0/3", "2/0", "2/-3", "2/1.5", "1e2/3", "2/3/4"])(
  "rejects an invalid limit at startup (%s)",
  (value) => {
    expect(() => new RateLimiter({ RATE_LIMIT_LOGIN_IP: value })).toThrow(
      "RATE_LIMIT_LOGIN_IP"
    );
  }
);
