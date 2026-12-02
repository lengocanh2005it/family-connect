import { Injectable } from "@nestjs/common";
import sharp, { type Sharp } from "sharp";
import { ValidationError } from "../../../shared/domain-error.js";
import {
  ImageSanitizerPort,
  type SanitizedImage,
} from "../application/image-sanitizer.port.js";
import type { AllowedMediaMimeType } from "../domain/media-format.js";

const FORMAT_ENCODER: Record<AllowedMediaMimeType, (pipeline: Sharp) => Sharp> =
  {
    "image/jpeg": (pipeline) => pipeline.jpeg({ quality: 90, mozjpeg: false }),
    "image/png": (pipeline) => pipeline.png(),
    "image/webp": (pipeline) => pipeline.webp({ quality: 90 }),
  };

@Injectable()
export class SharpImageSanitizer extends ImageSanitizerPort {
  async sanitize(
    buffer: Buffer,
    format: AllowedMediaMimeType
  ): Promise<SanitizedImage> {
    try {
      // .rotate() bakes EXIF orientation into pixels before re-encoding strips all metadata.
      // Never call .withMetadata(), so EXIF, GPS, device info, and embedded thumbnails are removed.
      const pipeline = FORMAT_ENCODER[format](sharp(buffer).rotate());
      const { data, info } = await pipeline.toBuffer({
        resolveWithObject: true,
      });

      if (!info.width || !info.height || data.length === 0) {
        throw new ValidationError("Invalid or corrupt image");
      }

      return {
        buffer: data,
        mimeType: format,
        sizeBytes: data.length,
        width: info.width,
        height: info.height,
      };
    } catch (error) {
      if (error instanceof ValidationError) throw error;
      throw new ValidationError("Invalid or corrupt image");
    }
  }
}
