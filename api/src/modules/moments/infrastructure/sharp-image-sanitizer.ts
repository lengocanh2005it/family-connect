import { Injectable } from "@nestjs/common";
import sharp, { type Sharp } from "sharp";
import { ValidationError } from "../../../shared/domain-error.js";
import {
  ImageSanitizerPort,
  type SanitizedImage,
} from "../application/image-sanitizer.port.js";
import type { AllowedMediaMimeType } from "../domain/media-format.js";

export const MAX_IMAGE_PIXELS = 40_000_000; // 40 MP cap to bound decoded memory allocation
export const MAX_IMAGE_DIMENSION = 16_384;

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
    format: AllowedMediaMimeType,
    squarePx?: number
  ): Promise<SanitizedImage> {
    try {
      const image = sharp(buffer, { limitInputPixels: MAX_IMAGE_PIXELS });
      const metadata = await image.metadata();
      if (
        !metadata.width ||
        !metadata.height ||
        metadata.width > MAX_IMAGE_DIMENSION ||
        metadata.height > MAX_IMAGE_DIMENSION ||
        metadata.width * metadata.height > MAX_IMAGE_PIXELS
      ) {
        throw new ValidationError(
          "Image dimensions exceed maximum allowed size"
        );
      }

      // .rotate() bakes EXIF orientation into pixels before re-encoding strips all metadata.
      // Never call .withMetadata(), so EXIF, GPS, device info, and embedded thumbnails are removed.
      const upright = image.rotate();
      const pipeline = FORMAT_ENCODER[format](
        squarePx === undefined
          ? upright
          : upright
              .resize(squarePx, squarePx, { fit: "cover" })
              .flatten({ background: "#ffffff" })
      );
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
