import { uuidV5 } from "./uuid-v5.js";

const DNS_NAMESPACE = "6ba7b810-9dad-11d1-80b4-00c04fd430c8";

it("matches the RFC 4122 / Python uuid5 vector for www.example.com", () => {
  expect(uuidV5("www.example.com", DNS_NAMESPACE)).toBe(
    "2ed6657d-e927-568b-95e1-2665a8aea6a2"
  );
});

it("is deterministic and differs per name", () => {
  const a = uuidV5("f1:u1", DNS_NAMESPACE);
  expect(uuidV5("f1:u1", DNS_NAMESPACE)).toBe(a);
  expect(uuidV5("f2:u1", DNS_NAMESPACE)).not.toBe(a);
});
