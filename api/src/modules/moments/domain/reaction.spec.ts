import { summarizeReactions } from "./reaction.js";

describe("summarizeReactions", () => {
  it("counts every type and finds the caller's own reaction", () => {
    const summary = summarizeReactions(
      [
        { userId: "alice", type: "LOVE" },
        { userId: "bob", type: "LOVE" },
        { userId: "carol", type: "HAHA" },
      ],
      "bob"
    );

    expect(summary).toEqual({
      counts: { LIKE: 0, LOVE: 2, HAHA: 1, WOW: 0, SAD: 0 },
      mine: "LOVE",
    });
  });

  it("has all zero counts and no reaction of mine when empty", () => {
    expect(summarizeReactions([], "bob")).toEqual({
      counts: { LIKE: 0, LOVE: 0, HAHA: 0, WOW: 0, SAD: 0 },
      mine: null,
    });
  });
});
