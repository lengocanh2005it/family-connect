import {
  SYNC_SETTLE_MS,
  SyncCursorInvalidError,
  SyncClock,
  SyncCursors,
  SyncPosition,
} from "./sync-cursor.js";

const NOW = new Date("2026-12-09T10:00:00.000Z");
const clock: SyncClock = { now: async () => NOW };
const cursors = new SyncCursors("test-secret", clock);
const STREAM = "members:6c1d6c43-8a4f-4a39-9c4e-1f2b3c4d5e6f";
const A = "00000000-0000-4000-8000-00000000000a";
const B = "00000000-0000-4000-8000-00000000000b";

const at = (secondsAgo: number, id = A): SyncPosition => ({
  updatedAt: new Date(NOW.getTime() - secondsAgo * 1000),
  id,
});

/** Decodes a cursor the codec just issued for STREAM. */
const position = (cursor: string) => cursors.decode(STREAM, cursor);

describe("SyncCursors", () => {
  it("treats a missing cursor as the start of the stream", async () => {
    expect(cursors.decode(STREAM, undefined)).toBeNull();
  });

  it("round-trips the last row of a page", async () => {
    const rows = [at(60, A), at(30, B), at(10)];
    const page = await cursors.page(STREAM, null, rows, 2);

    expect(page).toMatchObject({ items: rows.slice(0, 2), hasMore: true });
    expect(position(page.nextCursor)).toEqual(at(30, B));
  });

  it("keeps the tie-break id, so clock-equal rows are not skipped", async () => {
    const page = await cursors.page(STREAM, null, [at(60, A), at(60, B)], 1);

    expect(position(page.nextCursor)).toEqual(at(60, A));
  });

  it("holds the final cursor back by the settle window", async () => {
    const page = await cursors.page(STREAM, null, [at(1)], 10);

    expect(page.hasMore).toBe(false);
    expect(position(page.nextCursor)).toEqual({
      updatedAt: new Date(NOW.getTime() - SYNC_SETTLE_MS),
      id: "00000000-0000-0000-0000-000000000000",
    });
  });

  it("ends at the last row when it is older than the settle window", async () => {
    const page = await cursors.page(STREAM, null, [at(60)], 10);

    expect(position(page.nextCursor)).toEqual(at(60));
  });

  it("holds a full page back by the settle window too", async () => {
    // Rows stamped 1s ago fill the page, so hasMore is true. A row stamped
    // 2s ago by a transaction that commits after this read would sit behind
    // a cursor at the page's last row, and would never be sent.
    const after = at(60);
    const page = await cursors.page(STREAM, after, [at(1, A), at(1, B)], 1);

    expect(position(page.nextCursor)).toEqual({
      updatedAt: new Date(NOW.getTime() - SYNC_SETTLE_MS),
      id: "00000000-0000-0000-0000-000000000000",
    });
    // Calling again at once would return the same page: wait for the window.
    expect(page.hasMore).toBe(false);
  });

  it("keeps paging at the last row while it is older than the window", async () => {
    const page = await cursors.page(STREAM, null, [at(60, A), at(1, B)], 1);

    expect(page.hasMore).toBe(true);
    expect(position(page.nextCursor)).toEqual(at(60, A));
  });

  it("never moves the cursor backwards", async () => {
    const after = at(2, B);
    const page = await cursors.page(STREAM, after, [at(1)], 10);

    expect(position(page.nextCursor)).toEqual(after);
  });

  it("moves up to the settle window when nothing changed", async () => {
    const page = await cursors.page(STREAM, at(60), [], 10);

    expect(page).toMatchObject({ items: [], hasMore: false });
    expect(position(page.nextCursor)?.updatedAt).toEqual(
      new Date(NOW.getTime() - SYNC_SETTLE_MS)
    );
  });

  it("rejects a cursor issued for another stream", async () => {
    const { nextCursor } = await cursors.page(STREAM, null, [at(60)], 10);

    expect(() => cursors.decode("members:other", nextCursor)).toThrow(
      SyncCursorInvalidError
    );
  });

  it("rejects a cursor signed with another secret", async () => {
    const other = new SyncCursors("other-secret", clock);
    const { nextCursor } = await other.page(STREAM, null, [at(60)], 10);

    expect(() => position(nextCursor)).toThrow(SyncCursorInvalidError);
  });

  it("rejects a cursor whose position was edited", async () => {
    const { nextCursor } = await cursors.page(STREAM, null, [at(60)], 10);
    const [, mac] = nextCursor.split(".");
    const forged = Buffer.from(
      JSON.stringify({ v: 1, s: STREAM, t: NOW.toISOString(), id: A })
    ).toString("base64url");

    expect(() => position(`${forged}.${mac}`)).toThrow(SyncCursorInvalidError);
  });

  it.each(["", "garbage", "a.b", "...", "eyJ2IjoxfQ.AAAA"])(
    "rejects the malformed cursor %p with SYNC_CURSOR_INVALID",
    (cursor) => {
      expect(() => position(cursor)).toThrow(
        expect.objectContaining({ code: "SYNC_CURSOR_INVALID" })
      );
    }
  );
});
