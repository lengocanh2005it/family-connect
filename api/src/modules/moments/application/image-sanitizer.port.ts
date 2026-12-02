import type { AllowedMediaMimeType } from "../domain/media-format.js";

export interface SanitizedImage {
  buffer: Buffer;
  mimeType: AllowedMediaMimeType;
  sizeBytes: number;
  width: number;
  height: number;
}

export abstract class ImageSanitizerPort {
  abstract sanitize(
    buffer: Buffer,
    format: AllowedMediaMimeType
  ): Promise<SanitizedImage>;
}
