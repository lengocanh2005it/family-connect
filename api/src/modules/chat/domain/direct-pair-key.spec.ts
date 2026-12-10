import { directPairKey, freshDirectPairKey } from "./direct-pair-key.js";

it("builds a case-insensitive sorted pair key", () => {
  expect(directPairKey("B-User", "a-user")).toBe("a-user:b-user");
  expect(directPairKey("a-user", "B-User")).toBe("a-user:b-user");
});

it("gives a re-created thread a key distinct from the archived one", () => {
  const archived = directPairKey("a-user", "b-user");
  const fresh = freshDirectPairKey("b-user", "a-user", "thread-2");
  expect(fresh).toBe("a-user:b-user:thread-2");
  expect(fresh).not.toBe(archived);
});
