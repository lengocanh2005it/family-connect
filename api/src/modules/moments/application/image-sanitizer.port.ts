import type { AllowedMediaMimeType } from "../domain/media-format.js";

export interface SanitizedImage {
  buffer: Buffer;
  mimeType: AllowedMediaMimeType;
  sizeBytes: number;
  width: number;
  height: number;
}

export abstract class ImageSanitizerPort {
  /** Always encodes to `format`, whatever valid image the buffer holds; an unreadable buffer throws ValidationError. */
  abstract sanitize(
    buffer: Buffer,
    format: AllowedMediaMimeType
  ): Promise<SanitizedImage>;
}
