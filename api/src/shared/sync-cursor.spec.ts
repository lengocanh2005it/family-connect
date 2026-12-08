import { jest } from "@jest/globals";
import {
  SYNC_SETTLE_MS,
  SyncClock,
  SyncCursors,
  SyncPosition,
} from "./sync-cursor.js";

const NOW = new Date("2026-12-09T10:00:00.000Z");
const clock: SyncClock = { now: async () => NOW };
const cursors = new SyncCursors(clock);
const STREAM = "members:6c1d6c43-8a4f-4a39-9c4e-1f2b3c4d5e6f";
const A = "00000000-0000-4000-8000-00000000000a";
const B = "00000000-0000-4000-8000-00000000000b";
const SETTLED = {
  updatedAt: new Date(NOW.getTime() - SYNC_SETTLE_MS),
  id: "00000000-0000-0000-0000-000000000000",
};

const at = (secondsAgo: number, id = A): SyncPosition => ({
  updatedAt: new Date(NOW.getTime() - secondsAgo * 1000),
  id,
});

const position = (cursor: string) => cursors.decode(STREAM, cursor);
const encode = (p: SyncPosition) =>
  Buffer.from(
    JSON.stringify({ v: 1, s: STREAM, t: p.updatedAt.toISOString(), id: p.id })
  ).toString("base64url");

/** One sync call whose store holds `rows` (already after `after`). */
const run = (after: SyncPosition | null, rows: SyncPosition[], limit: number) =>
  cursors.read(
    STREAM,
    { since: after ? encode(after) : undefined, limit },
    async (_after, take) => rows.slice(0, take)
  );

describe("SyncCursors", () => {
  it("treats a missing cursor as the start of the stream", () => {
    expect(cursors.decode(STREAM, undefined)).toBeNull();
  });

  it("resumes after the last row of a full page", async () => {
    const rows = [at(60, A), at(30, B), at(10)];
    const page = await run(null, rows, 2);

    expect(page).toMatchObject({ items: rows.slice(0, 2), hasMore: true });
    expect(position(page.nextCursor)).toEqual(at(30, B));
  });

  it("keeps the tie-break id, so rows with equal timestamps are not skipped", async () => {
    const page = await run(null, [at(60, A), at(60, B)], 1);

    expect(position(page.nextCursor)).toEqual(at(60, A));
  });

  it("ends at the last row when it is older than the settle window", async () => {
    const page = await run(null, [at(60)], 10);

    expect(page.hasMore).toBe(false);
    expect(position(page.nextCursor)).toEqual(at(60));
  });

  it("holds the cursor back by the settle window, so a late commit is not skipped", async () => {
    const page = await run(null, [at(1)], 10);

    expect(page.hasMore).toBe(false);
    expect(position(page.nextCursor)).toEqual(SETTLED);
  });

  it("ends a full page that reaches into the settle window", async () => {
    const page = await run(at(60), [at(1, A), at(1, B)], 1);

    // An immediate retry would read the same rows: the rest comes next sync.
    expect(page.hasMore).toBe(false);
    expect(position(page.nextCursor)).toEqual(SETTLED);
  });

  it("never moves the cursor backwards", async () => {
    const after = at(2, B);
    const page = await run(after, [at(1)], 10);

    expect(position(page.nextCursor)).toEqual(after);
  });

  it("moves up to the settle window when nothing changed", async () => {
    const page = await run(at(60), [], 10);

    expect(page).toMatchObject({ items: [], hasMore: false });
    expect(position(page.nextCursor)).toEqual(SETTLED);
  });

  it("reads the clock before the rows, so the window covers the whole read", async () => {
    const calls: string[] = [];
    const ordered = new SyncCursors({
      now: async () => (calls.push("clock"), NOW),
    });
    await ordered.read(STREAM, {}, async () => (calls.push("rows"), []));

    expect(calls).toEqual(["clock", "rows"]);
  });

  it("passes the decoded position and limit + 1 to the store", async () => {
    const fetch = jest.fn(async () => []);
    await cursors.read(STREAM, { since: encode(at(60)), limit: 5 }, fetch);

    expect(fetch).toHaveBeenCalledWith(at(60), 6);
  });

  it("rejects a cursor issued for another stream", async () => {
    const { nextCursor } = await run(null, [at(60)], 10);

    expect(() => cursors.decode("members:other", nextCursor)).toThrow(
      expect.objectContaining({ code: "SYNC_CURSOR_INVALID" })
    );
  });

  it.each([
    "",
    "garbage",
    "a.b",
    Buffer.from("null").toString("base64url"),
    Buffer.from(
      JSON.stringify({ v: 1, s: STREAM, t: "not a date", id: A })
    ).toString("base64url"),
    Buffer.from(
      JSON.stringify({ v: 1, s: STREAM, t: NOW.toISOString(), id: "x" })
    ).toString("base64url"),
  ])("rejects the malformed cursor %p with SYNC_CURSOR_INVALID", (cursor) => {
    expect(() => position(cursor)).toThrow(
      expect.objectContaining({ code: "SYNC_CURSOR_INVALID" })
    );
  });
});
