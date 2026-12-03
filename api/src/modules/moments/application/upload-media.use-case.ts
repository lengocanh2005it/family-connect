import { Injectable } from "@nestjs/common";
import {
  PayloadTooLargeError,
  ValidationError,
} from "../../../shared/domain-error.js";
import { IdGenerator } from "../../../shared/id-generator.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import {
  detectImageFormat,
  extensionForMimeType,
  MAX_MEDIA_SIZE_BYTES,
} from "../domain/media-format.js";

export { MAX_MEDIA_SIZE_BYTES };
import { ImageSanitizerPort } from "./image-sanitizer.port.js";
import { MediaStoragePort } from "./media-storage.port.js";
import { MediaRepository } from "./media.repository.js";

export interface UploadMediaCommand {
  callerId: string;
  familyId: string;
  buffer: Buffer;
}

export interface UploadMediaResult {
  id: string;
  familyId: string;
  uploaderId: string;
  mimeType: string;
  sizeBytes: number;
  width: number;
  height: number;
  createdAt: Date;
}

@Injectable()
export class UploadMediaUseCase {
  constructor(
    private readonly familyAccess: FamilyAccessPolicy,
    private readonly imageSanitizer: ImageSanitizerPort,
    private readonly mediaStorage: MediaStoragePort,
    private readonly mediaRepo: MediaRepository,
    private readonly idGenerator: IdGenerator
  ) {}

  async execute(command: UploadMediaCommand): Promise<UploadMediaResult> {
    await this.familyAccess.getFamilyForActiveMember(
      command.callerId,
      command.familyId
    );

    if (command.buffer.length === 0) {
      throw new ValidationError("Image file is required");
    }
    if (command.buffer.length > MAX_MEDIA_SIZE_BYTES) {
      throw new PayloadTooLargeError("File exceeds 10 MB limit");
    }

    const detectedMime = detectImageFormat(command.buffer);
    if (!detectedMime) {
      throw new ValidationError(
        "Unsupported image format. Allowed formats: JPEG, PNG, WebP"
      );
    }

    const sanitized = await this.imageSanitizer.sanitize(
      command.buffer,
      detectedMime
    );
    const extension = extensionForMimeType(sanitized.mimeType);
    const storagePath = await this.mediaStorage.save(
      sanitized.buffer,
      extension
    );

    try {
      const record = await this.mediaRepo.create({
        id: this.idGenerator.next(),
        familyId: command.familyId,
        uploaderId: command.callerId,
        storagePath,
        mimeType: sanitized.mimeType,
        sizeBytes: sanitized.sizeBytes,
      });

      return {
        id: record.id,
        familyId: record.familyId,
        uploaderId: record.uploaderId,
        mimeType: record.mimeType,
        sizeBytes: record.sizeBytes,
        width: sanitized.width,
        height: sanitized.height,
        createdAt: record.createdAt,
      };
    } catch (error) {
      await this.mediaStorage.delete(storagePath).catch(() => undefined);
      throw error;
    }
  }
}
