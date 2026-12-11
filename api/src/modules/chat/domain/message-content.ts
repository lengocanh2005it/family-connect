/**
 * What a chat message carries (F16, F18). A LOCATION message holds a fixed
 * snapshot taken once on the sender's phone: it is stored as sent, never
 * updated, and never turns into live tracking (T09).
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
export type MessageContent = TextContent | LocationContent;
export type MessageType = MessageContent["type"];

/**
 * How far ahead of the server clock a capture time may be, for phones whose
 * clock runs fast. An old capture time is fine: the app shows its age.
 */
export const MAX_CAPTURED_AT_SKEW_MS = 5 * 60 * 1000;

export function isPlausibleCaptureTime(capturedAt: Date, now: Date): boolean {
  return capturedAt.getTime() <= now.getTime() + MAX_CAPTURED_AT_SKEW_MS;
}

/** True when two snapshots hold the same values, so a resend is a retry. */
export function sameSnapshot(a: LocationSnapshot, b: LocationSnapshot) {
  return (
    a.lat === b.lat &&
    a.lon === b.lon &&
    a.accuracy === b.accuracy &&
    a.capturedAt.getTime() === b.capturedAt.getTime()
  );
}
