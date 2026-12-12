import { emptyReactionCounts, summarizeReactions } from "./reaction.js";

describe("summarizeReactions", () => {
  it("returns every type at 0 and no own reaction when nobody reacted", () => {
    expect(summarizeReactions([], "viewer")).toEqual({
      counts: emptyReactionCounts(),
      mine: null,
    });
  });

  it("counts each member once per type and finds the viewer's own reaction", () => {
    const summary = summarizeReactions(
      [
        { userId: "a", type: "LIKE" },
        { userId: "b", type: "LIKE" },
        { userId: "viewer", type: "SAD" },
      ],
      "viewer"
    );
    expect(summary.counts).toEqual({
      LIKE: 2,
      LOVE: 0,
      HAHA: 0,
      WOW: 0,
      SAD: 1,
    });
    expect(summary.mine).toBe("SAD");
  });

  it("returns no own reaction when only others reacted", () => {
    expect(
      summarizeReactions([{ userId: "a", type: "WOW" }], "viewer").mine
    ).toBeNull();
  });
});
