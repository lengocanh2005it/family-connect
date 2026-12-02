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

it.each(["", "0/3", "2/0", "2/-3", "2/1.5", "1e2/3", "2/3/4"])(
  "rejects an invalid limit at startup (%s)",
  (value) => {
    expect(() => new RateLimiter({ RATE_LIMIT_LOGIN_IP: value })).toThrow(
      "RATE_LIMIT_LOGIN_IP"
    );
  }
);
