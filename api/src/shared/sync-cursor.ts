import { ValidationError } from "./domain-error.js";

/** A point in a change stream, ordered by (updatedAt, id) ascending. */
export type SyncPosition = { updatedAt: Date; id: string };

export type SyncPage<T> = { items: T[]; nextCursor: string; hasMore: boolean };

/**
 * How far a cursor stays behind the database clock. A row stamped just before
 * a read but committed just after it would otherwise sit behind the cursor and
 * never be sent. Rows in the window are sent again next time (at least once).
 */
export const SYNC_SETTLE_MS = 5_000;
export const DEFAULT_SYNC_LIMIT = 100;
export const MAX_SYNC_LIMIT = 500;

const VERSION = 1;
const NIL_ID = "00000000-0000-0000-0000-000000000000";
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/** Time of the database that stamps `updated_at`. */
export abstract class SyncClock {
  abstract now(): Promise<Date>;
}

/** 400 with its own code, so the client drops the cursor and resyncs. */
export class SyncCursorInvalidError extends ValidationError {
  override readonly code: string = "SYNC_CURSOR_INVALID";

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
 * Issues and checks the opaque cursors of every sync stream (W3-B6,
 * docs/contracts/sync.md). A cursor is base64url JSON bound to one stream,
 * such as `messages:<conversationId>`. Like the history cursor it is only a
 * position, not a credential: access is checked before it is read and the
 * query stays scoped to the stream, so it is unsigned on purpose.
 */
export class SyncCursors {
  constructor(
    private readonly clock: SyncClock,
    private readonly settleMs = SYNC_SETTLE_MS
  ) {}

  /** Null for a first sync. Throws SyncCursorInvalidError for anything else. */
  decode(stream: string, cursor: string | undefined): SyncPosition | null {
    if (cursor === undefined) return null;
    let value: { v?: unknown; s?: unknown; t?: unknown; id?: unknown };
    try {
      value = JSON.parse(Buffer.from(cursor, "base64url").toString("utf8"));
    } catch {
      throw new SyncCursorInvalidError();
    }
    const updatedAt = new Date(typeof value?.t === "string" ? value.t : NaN);
    if (
      value?.v !== VERSION ||
      value.s !== stream ||
      typeof value.id !== "string" ||
      !UUID.test(value.id) ||
      Number.isNaN(updatedAt.getTime())
    ) {
      throw new SyncCursorInvalidError();
    }
    return { updatedAt, id: value.id };
  }

  /**
   * One sync call: decodes `since`, then reads the clock, then the rows after
   * the cursor (oldest first, `limit + 1` so the extra row tells whether more
   * pages follow). The clock comes first so every row stamped before the
   * settle point was already stamped when the rows were read.
   */
  async read<T extends SyncPosition>(
    stream: string,
    query: { since?: string; limit?: number },
    fetch: (after: SyncPosition | null, take: number) => Promise<T[]>
  ): Promise<SyncPage<T>> {
    const after = this.decode(stream, query.since);
    const limit = query.limit ?? DEFAULT_SYNC_LIMIT;
    const settled = {
      updatedAt: new Date((await this.clock.now()).getTime() - this.settleMs),
      id: NIL_ID,
    };
    const rows = await fetch(after, limit + 1);
    const items = rows.slice(0, limit);
    const last = items.at(-1);
    // A full page whose last row is settled keeps paging from that row. One
    // that reaches into the window ends the sync: an immediate retry would
    // read the same rows, and the rest arrives once the window has passed.
    if (rows.length > limit && last && compare(last, settled) <= 0) {
      return { items, hasMore: true, nextCursor: this.encode(stream, last) };
    }
    let next = min(last ?? settled, settled);
    if (after) next = max(after, next);
    return { items, hasMore: false, nextCursor: this.encode(stream, next) };
  }

  private encode(stream: string, position: SyncPosition): string {
    return Buffer.from(
      JSON.stringify({
        v: VERSION,
        s: stream,
        t: position.updatedAt.toISOString(),
        id: position.id,
      })
    ).toString("base64url");
  }
}
