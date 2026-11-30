import { Injectable } from "@nestjs/common";
import {
  PayloadTooLargeError,
  UnsupportedMediaTypeError,
} from "../../../shared/domain-error.js";
import { IdGenerator } from "../../../shared/id-generator.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import { MAX_MEDIA_BYTES, sniffImageType } from "../domain/image-type.js";
import {
  FileStorage,
  ImageSanitizer,
  MediaRecord,
  MediaRepository,
} from "./media.ports.js";

// Presentation stops reading the upload at the same cap.
export { MAX_MEDIA_BYTES };

export type UploadMediaCommand = {
  callerId: string;
  familyId: string;
  /**
   * Reads the uploaded file. Called only after the membership check, so an
   * outsider gets 404 whatever they sent and their body is never buffered.
   */
  readFile: () => Promise<Uint8Array>;
};

/**
 * W2-T2 / W2-T3: stores a family photo privately.
 * Membership first (404 for outsiders), then size and magic-byte type checks,
 * then a re-encode that drops EXIF/GPS before anything touches the disk.
 */
@Injectable()
export class UploadMediaUseCase {
  constructor(
    private readonly familyAccess: FamilyAccessPolicy,
    private readonly media: MediaRepository,
    private readonly storage: FileStorage,
    private readonly sanitizer: ImageSanitizer,
    private readonly ids: IdGenerator
  ) {}

  async execute(command: UploadMediaCommand): Promise<MediaRecord> {
    const { callerId, familyId } = command;
    await this.familyAccess.getFamilyForActiveMember(callerId, familyId);
    const bytes = await command.readFile();

    if (bytes.byteLength > MAX_MEDIA_BYTES)
      throw new PayloadTooLargeError("Photo is larger than 10 MB");
    const mimeType = sniffImageType(bytes);
    if (!mimeType)
      throw new UnsupportedMediaTypeError("Only JPEG, PNG or WebP photos");

    const clean = await this.sanitizer.reencode(bytes, mimeType);
    const storageKey = await this.storage.save(clean.bytes);
    try {
      return await this.media.create({
        id: this.ids.next(),
        familyId,
        uploaderId: callerId,
        storageKey,
        mimeType,
        sizeBytes: clean.bytes.byteLength,
        width: clean.width,
        height: clean.height,
      });
    } catch (error) {
      // No row points at the file, so nobody could ever read it: drop it.
      await this.storage.remove(storageKey).catch(() => undefined);
      throw error;
    }
  }
}
