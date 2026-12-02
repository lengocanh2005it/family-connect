import { ValidationError } from "../../../shared/domain-error.js";

export const MOMENT_CAPTION_MAX_LENGTH = 2000;
export const MOMENT_PLACE_NAME_MAX_LENGTH = 200;
export const MOMENT_MEDIA_MAX_COUNT = 10;
export const COMMENT_BODY_MAX_LENGTH = 2000;
export const DEFAULT_PAGE_LIMIT = 20;
export const MAX_PAGE_LIMIT = 100;

export function normalizeOptionalText(
  value: string | null | undefined,
  maxLength: number,
  fieldName: string
): string | null {
  if (value === undefined || value === null) return null;
  const trimmed = value.trim();
  if (trimmed.length === 0) return null;
  if (trimmed.length > maxLength) {
    throw new ValidationError(
      `${fieldName} must be at most ${maxLength} characters`
    );
  }
  return trimmed;
}

export function validateCoordinates(
  lat: number | null | undefined,
  lon: number | null | undefined
): { lat: number | null; lon: number | null } {
  const hasLat = lat !== undefined && lat !== null;
  const hasLon = lon !== undefined && lon !== null;
  if (!hasLat && !hasLon) {
    return { lat: null, lon: null };
  }
  if (hasLat !== hasLon) {
    throw new ValidationError("Both lat and lon must be provided together");
  }
  if (
    !Number.isFinite(lat) ||
    !Number.isFinite(lon) ||
    lat! < -90 ||
    lat! > 90 ||
    lon! < -180 ||
    lon! > 180
  ) {
    throw new ValidationError("Coordinates out of range");
  }
  return { lat: lat!, lon: lon! };
}

export function deduplicateMediaIds(
  mediaIds: readonly string[] | undefined
): string[] {
  if (!mediaIds || mediaIds.length === 0) return [];
  const unique = [...new Set(mediaIds)];
  if (unique.length > MOMENT_MEDIA_MAX_COUNT) {
    throw new ValidationError(
      `At most ${MOMENT_MEDIA_MAX_COUNT} media items can be attached`
    );
  }
  return unique;
}

export function normalizeCommentBody(body: string): string {
  const trimmed = body.trim();
  if (trimmed.length === 0) {
    throw new ValidationError("Comment body cannot be blank");
  }
  if (trimmed.length > COMMENT_BODY_MAX_LENGTH) {
    throw new ValidationError(
      `Comment body must be at most ${COMMENT_BODY_MAX_LENGTH} characters`
    );
  }
  return trimmed;
}

export function encodeCursor(createdAt: Date, id: string): string {
  return Buffer.from(
    JSON.stringify({ t: createdAt.toISOString(), id }),
    "utf8"
  ).toString("base64url");
}

const UUID_PATTERN =
  /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export function decodeCursor(cursor: string): { createdAt: Date; id: string } {
  try {
    const raw = Buffer.from(cursor, "base64url").toString("utf8");
    const parsed = JSON.parse(raw) as { t?: unknown; id?: unknown };
    if (
      typeof parsed?.t !== "string" ||
      typeof parsed?.id !== "string" ||
      !UUID_PATTERN.test(parsed.id)
    ) {
      throw new Error("Invalid cursor shape");
    }
    const createdAt = new Date(parsed.t);
    if (Number.isNaN(createdAt.getTime())) {
      throw new Error("Invalid cursor timestamp");
    }
    return { createdAt, id: parsed.id };
  } catch {
    throw new ValidationError("Invalid cursor");
  }
}
