/**
 * What a chat message carries (F16, F18, F20). A LOCATION message holds a fixed
 * snapshot taken once on the sender's phone: it is stored as sent, never
 * updated, and never turns into live tracking (T09). A HELP message is a
 * request for help a member writes to the family, with the same kind of
 * snapshot when the sender attaches one. It is an ordinary message, not an
 * emergency service.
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
/** A sanitized photo already stored by the media module (F18). */
export type PhotoContent = { type: "PHOTO"; mediaId: string };
export type HelpContent = {
  type: "HELP";
  body: string;
  location: LocationSnapshot | null;
};
export type MessageContent =
  TextContent | LocationContent | PhotoContent | HelpContent;

export type MessageType = MessageContent["type"];

/** The snapshot a message carries, whatever its type; null when it has none. */
export function snapshotOf(content: MessageContent): LocationSnapshot | null {
  return content.type === "TEXT" || content.type === "PHOTO"
    ? null
    : content.location;
}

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
