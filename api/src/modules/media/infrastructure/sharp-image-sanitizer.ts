import { Injectable } from "@nestjs/common";
import sharp from "sharp";
import { UnsupportedMediaTypeError } from "../../../shared/domain-error.js";
import type { ImageMimeType } from "../domain/image-type.js";
import { CleanImage, ImageSanitizer } from "../application/media.ports.js";

// Guards against decompression bombs: a 10 MB file can claim huge dimensions.
// 50 megapixels covers current phone cameras.
const MAX_INPUT_PIXELS = 50_000_000;

/**
 * W2-T3: decodes and re-encodes the photo with sharp (libvips). sharp drops all
 * metadata (EXIF incl. GPS, XMP, IPTC, ICC) unless asked to keep it, so the
 * output never carries the camera's location. `rotate()` first applies the
 * EXIF orientation to the pixels, so the photo still looks upright.
 */
@Injectable()
export class SharpImageSanitizer extends ImageSanitizer {
  async reencode(bytes: Uint8Array, type: ImageMimeType): Promise<CleanImage> {
    const image = sharp(bytes, {
      limitInputPixels: MAX_INPUT_PIXELS,
      failOn: "error",
    }).rotate();
    const encoded =
      type === "image/png"
        ? image.png()
        : type === "image/webp"
          ? image.webp({ quality: 85 })
          : image.jpeg({ quality: 85, mozjpeg: true });
    try {
      const { data, info } = await encoded.toBuffer({
        resolveWithObject: true,
      });
      return { bytes: data, width: info.width, height: info.height };
    } catch {
      throw new UnsupportedMediaTypeError("Photo could not be decoded");
    }
  }
}
