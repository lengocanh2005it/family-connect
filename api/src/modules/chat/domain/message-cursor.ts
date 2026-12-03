const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/**
 * Opaque history cursor: the (createdAt, id) of the last message on a page.
 * It is only a position, not a credential: membership of the conversation is
 * checked before it is used and the query stays scoped to that conversation,
 * so a hand-built cursor can reveal nothing that paging could not. Unsigned
 * on purpose.
 */
export type CursorPosition = { createdAt: Date; id: string };

export function encodeMessageCursor(position: CursorPosition): string {
  return Buffer.from(
    JSON.stringify({ t: position.createdAt.toISOString(), id: position.id })
  ).toString("base64url");
}

/** Returns null when the cursor is malformed (not the `encodeMessageCursor` shape). */
export function decodeMessageCursor(cursor: string): CursorPosition | null {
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
