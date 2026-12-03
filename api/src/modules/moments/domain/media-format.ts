export const MAX_MEDIA_SIZE_BYTES = 10 * 1024 * 1024; // 10 MiB hard limit

export type AllowedMediaMimeType = "image/jpeg" | "image/png" | "image/webp";

const EXTENSION_BY_MIME: Record<AllowedMediaMimeType, string> = {
  "image/jpeg": "jpg",
  "image/png": "png",
  "image/webp": "webp",
};

const PNG_SIGNATURE = [0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a];

function startsWithBytes(buffer: Buffer, bytes: number[], offset = 0): boolean {
  if (buffer.length < offset + bytes.length) return false;
  return bytes.every((byte, index) => buffer[offset + index] === byte);
}

/**
 * Detects an allowed image MIME type solely from magic bytes in the buffer.
 * Returns null if the buffer is empty or does not match JPEG, PNG, or WebP.
 */
export function detectImageFormat(buffer: Buffer): AllowedMediaMimeType | null {
  if (startsWithBytes(buffer, [0xff, 0xd8, 0xff])) {
    return "image/jpeg";
  }
  if (startsWithBytes(buffer, PNG_SIGNATURE)) {
    return "image/png";
  }
  if (
    buffer.length >= 12 &&
    startsWithBytes(buffer, [0x52, 0x49, 0x46, 0x46], 0) && // RIFF
    startsWithBytes(buffer, [0x57, 0x45, 0x42, 0x50], 8) // WEBP
  ) {
    return "image/webp";
  }
  return null;
}

export function extensionForMimeType(mimeType: AllowedMediaMimeType): string {
  return EXTENSION_BY_MIME[mimeType];
}
