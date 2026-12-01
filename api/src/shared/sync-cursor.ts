import { createHmac, timingSafeEqual } from "node:crypto";
import { ValidationError } from "./domain-error.js";

/** A point in a change stream, ordered by (updatedAt, id) ascending. */
export type SyncPosition = { updatedAt: Date; id: string };

export type SyncPage<T> = { items: T[]; nextCursor: string; hasMore: boolean };

/**
 * How far the final cursor of a sync stays behind the clock. A row stamped
 * just before a read but committed just after it would otherwise fall behind
 * the cursor and never be sent. Rows in the window are sent again next time.
 */
export const SYNC_SETTLE_MS = 5_000;
export const DEFAULT_SYNC_LIMIT = 100;
/**
 * A cursor older than this (counted from the response that issued it) is
 * rejected with SYNC_CURSOR_INVALID, so the client resyncs from a snapshot.
 * Retention jobs may purge tombstones once they are older than this, because
 * no accepted cursor can still be waiting for them.
 */
export const SYNC_CURSOR_MAX_AGE_MS = 30 * 24 * 60 * 60 * 1000;
export const MAX_SYNC_LIMIT = 500;

const VERSION = 1;
const MAC_BYTES = 16;
const NIL_ID = "00000000-0000-0000-0000-000000000000";
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/**
 * Time of the database that stamps `updated_at`. The settle window must be
 * measured on that clock, not the API server's, or skew between them would
 * hold cursors back (or push them past rows not yet committed).
 */
export abstract class SyncClock {
  abstract now(): Promise<Date>;
}

/** 400 with its own code, so the client knows to drop the cursor and resync. */
export class SyncCursorInvalidError extends ValidationError {
  readonly code: string = "SYNC_CURSOR_INVALID";

  constructor() {
    super("Invalid sync cursor");
  }
}

const compare = (a: SyncPosition, b: SyncPosition) =>
  a.updatedAt.getTime() - b.updatedAt.getTime() ||
  (a.id < b.id ? -1 : a.id > b.id ? 1 : 0);
const min = (a: SyncPosition, b: SyncPosition) => (compare(a, b) <= 0 ? a : b);
const max = (a: SyncPosition, b: SyncPosition) => (compare(a, b) >= 0 ? a : b);

/**
 * Issues and checks the opaque cursors of every sync stream (W3-B6). A cursor
 * is `base64url(payload).base64url(hmac)`, bound to one stream such as
 * `members:<familyId>`, so it cannot be edited or replayed on another stream.
 * Access is still checked on every call; the cursor only says where to resume.
 */
export class SyncCursors {
  private readonly key: Buffer;

  constructor(
    secret: string,
    private readonly clock: SyncClock,
    private readonly settleMs = SYNC_SETTLE_MS,
    private readonly maxAgeMs = SYNC_CURSOR_MAX_AGE_MS
  ) {
    this.key = createHmac("sha256", secret)
      .update("family-connect/sync-cursor")
      .digest();
  }

  /**
   * Null for a first sync. Throws SyncCursorInvalidError for anything else,
   * including a cursor issued more than SYNC_CURSOR_MAX_AGE_MS ago.
   */
  async decode(
    stream: string,
    cursor: string | undefined
  ): Promise<SyncPosition | null> {
    if (cursor === undefined) return null;
    const [payload, mac, ...rest] = cursor.split(".");
    if (!payload || !mac || rest.length > 0) throw new SyncCursorInvalidError();
    const given = Buffer.from(mac, "base64url");
    const expected = this.sign(payload);
    if (given.length !== expected.length || !timingSafeEqual(given, expected)) {
      throw new SyncCursorInvalidError();
    }
    const value = JSON.parse(
      Buffer.from(payload, "base64url").toString("utf8")
    ) as { v?: unknown; s?: unknown; t?: unknown; id?: unknown; i?: unknown };
    const updatedAt = new Date(typeof value.t === "string" ? value.t : NaN);
    // Cursors issued before `i` existed count from their position, which is
    // never later than when they were issued.
    const issuedAt =
      value.i === undefined
        ? updatedAt
        : new Date(typeof value.i === "string" ? value.i : NaN);
    if (
      value.v !== VERSION ||
      value.s !== stream ||
      typeof value.id !== "string" ||
      !UUID.test(value.id) ||
      Number.isNaN(updatedAt.getTime()) ||
      Number.isNaN(issuedAt.getTime())
    ) {
      throw new SyncCursorInvalidError();
    }
    const now = await this.clock.now();
    if (now.getTime() - issuedAt.getTime() > this.maxAgeMs) {
      throw new SyncCursorInvalidError();
    }
    return { updatedAt, id: value.id };
  }

  /**
   * Builds the response from rows read after `after`, oldest first, fetched
   * with `limit + 1` so one extra row tells whether more pages follow.
   */
  async page<T extends SyncPosition>(
    stream: string,
    after: SyncPosition | null,
    rows: T[],
    limit: number
  ): Promise<SyncPage<T>> {
    const items = rows.slice(0, limit);
    const last = items.at(-1);
    const now = await this.clock.now();
    const settled = {
      updatedAt: new Date(now.getTime() - this.settleMs),
      id: NIL_ID,
    };
    // The settle window applies to every page, not only the last one: a row
    // stamped before `last` but committed after this read would otherwise sit
    // behind the cursor forever. A full page that reaches into the window
    // ends the sync (hasMore false), since an immediate retry would read the
    // same rows; the rest arrives once the window has passed.
    if (rows.length > limit && last && compare(last, settled) <= 0) {
      return {
        items,
        hasMore: true,
        nextCursor: this.encode(stream, last, now),
      };
    }
    let next = min(last ?? settled, settled);
    if (after) next = max(after, next);
    return {
      items,
      hasMore: false,
      nextCursor: this.encode(stream, next, now),
    };
  }

  private encode(
    stream: string,
    position: SyncPosition,
    issuedAt: Date
  ): string {
    const payload = Buffer.from(
      JSON.stringify({
        v: VERSION,
        s: stream,
        t: position.updatedAt.toISOString(),
        id: position.id,
        i: issuedAt.toISOString(),
      })
    ).toString("base64url");
    return `${payload}.${this.sign(payload).toString("base64url")}`;
  }

  private sign(payload: string): Buffer {
    return createHmac("sha256", this.key)
      .update(payload)
      .digest()
      .subarray(0, MAC_BYTES);
  }
}
