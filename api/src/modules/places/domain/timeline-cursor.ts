const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/** Opaque timeline cursor: the (createdAt, id) of the last check-in on a page. */
export type CursorPosition = { createdAt: Date; id: string };

export function encodeTimelineCursor(position: CursorPosition): string {
  return Buffer.from(
    JSON.stringify({ t: position.createdAt.toISOString(), id: position.id })
  ).toString("base64url");
}

/** Returns null when the cursor was not produced by `encodeTimelineCursor`. */
export function decodeTimelineCursor(cursor: string): CursorPosition | null {
  try {
    const value: unknown = JSON.parse(
      Buffer.from(cursor, "base64url").toString("utf8")
    );
    if (typeof value !== "object" || value === null) return null;
    const { t, id } = value as { t?: unknown; id?: unknown };
    if (typeof t !== "string" || typeof id !== "string" || !UUID.test(id)) {
      return null;
    }
    const createdAt = new Date(t);
    return Number.isNaN(createdAt.getTime()) ? null : { createdAt, id };
  } catch {
    return null;
  }
}
