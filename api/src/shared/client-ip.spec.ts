import { parseTrustProxy } from "./client-ip.js";

it.each([
  "true",
  "1",
  "loopback",
  "300.1.2.3",
  "10.0.0.1/33",
  "::1/129",
  "::1,",
])("rejects unsafe or invalid TRUST_PROXY value %j", (value) =>
  expect(() => parseTrustProxy(value)).toThrow("TRUST_PROXY")
);

it("accepts valid zero-length CIDRs", () => {
  expect(parseTrustProxy("0.0.0.0/0,::/0")).toEqual(["0.0.0.0/0", "::/0"]);
});
