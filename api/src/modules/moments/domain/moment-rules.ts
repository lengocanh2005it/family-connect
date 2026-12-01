import { ValidationError } from "../../../shared/domain-error.js";

export const MAX_CAPTION_LENGTH = 2000;
export const MAX_PHOTOS = 10;
/** Device clocks drift; a moment a little "in the future" is still fine. */
export const MAX_FUTURE_SKEW_MS = 5 * 60_000;

/** A place the author typed or picked (F13). Never verified by the server. */
export type MomentPlace = {
  label: string;
  lat: number | null;
  lon: number | null;
};

export type PlaceInput = {
  label: string;
  lat?: number | null;
  lon?: number | null;
};

/** Coordinates are optional, but a point needs both halves. */
export function toPlace(
  input: PlaceInput | null | undefined
): MomentPlace | null {
  if (!input) return null;
  const lat = input.lat ?? null;
  const lon = input.lon ?? null;
  if ((lat === null) !== (lon === null)) {
    throw new ValidationError("Send lat and lon together");
  }
  return { label: input.label, lat, lon };
}

/** Defaults to now; rejects a time clearly in the future. */
export function toMomentAt(input: Date | undefined, now: Date): Date {
  if (input === undefined) return now;
  if (input.getTime() > now.getTime() + MAX_FUTURE_SKEW_MS) {
    throw new ValidationError("momentAt must not be in the future");
  }
  return input;
}

/** Trimmed caption; empty means none. */
export function toCaption(input: string | null | undefined): string | null {
  const caption = input?.trim() ?? "";
  return caption === "" ? null : caption;
}

export const MAX_COMMENT_LENGTH = 1000;

/** A comment body is trimmed and must not be blank (F14). */
export function toCommentBody(input: string): string {
  const body = input.trim();
  if (body === "" || body.length > MAX_COMMENT_LENGTH) {
    throw new ValidationError(
      `Comment must be 1–${MAX_COMMENT_LENGTH} characters`
    );
  }
  return body;
}
