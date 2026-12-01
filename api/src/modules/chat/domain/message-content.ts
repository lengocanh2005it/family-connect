/**
 * What a chat message carries (F18). A LOCATION message holds a fixed
 * snapshot taken once on the sender's device: it is never updated and never
 * turns into live tracking (T09).
 */
export type LocationSnapshot = {
  lat: number;
  lon: number;
  /** Horizontal accuracy radius in metres. */
  accuracy: number;
  capturedAt: Date;
};

export type TextContent = { type: "TEXT"; body: string };
export type LocationContent = { type: "LOCATION"; location: LocationSnapshot };
export type PhotoContent = { type: "PHOTO"; mediaId: string };

export type MessageContent = TextContent | LocationContent | PhotoContent;

export type MessageType = MessageContent["type"];

/**
 * How far ahead of the server clock a capture time may be. Same tolerance as
 * the location module's freshness rule, for phones with a fast clock.
 */
export const MAX_CAPTURED_AT_SKEW_MS = 5 * 60 * 1000;

/** False when the snapshot claims to be taken in the future. */
export function isPlausibleCaptureTime(capturedAt: Date, now: Date): boolean {
  return capturedAt.getTime() <= now.getTime() + MAX_CAPTURED_AT_SKEW_MS;
}

/** True when two snapshots hold the same values, so a retry matches. */
export function sameSnapshot(a: LocationSnapshot, b: LocationSnapshot) {
  return (
    a.lat === b.lat &&
    a.lon === b.lon &&
    a.accuracy === b.accuracy &&
    a.capturedAt.getTime() === b.capturedAt.getTime()
  );
}
