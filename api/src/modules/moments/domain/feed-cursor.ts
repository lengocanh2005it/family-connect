const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/** Opaque page cursor: the (createdAt, id) of the last item on a page. */
export type FeedPosition = { createdAt: Date; id: string };

export function encodeFeedCursor(position: FeedPosition): string {
  return Buffer.from(
    JSON.stringify({ t: position.createdAt.toISOString(), id: position.id })
  ).toString("base64url");
}

/** Returns null when the cursor was not produced by `encodeFeedCursor`. */
export function decodeFeedCursor(cursor: string): FeedPosition | null {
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
