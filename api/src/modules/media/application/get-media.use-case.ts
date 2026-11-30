import { Injectable } from "@nestjs/common";
import type { Readable } from "node:stream";
import { NotFoundError } from "../../../shared/domain-error.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import type { ImageMimeType } from "../domain/image-type.js";
import { FileStorage, MediaRepository } from "./media.ports.js";

export type MediaDownload = {
  mimeType: ImageMimeType;
  sizeBytes: number;
  content: Readable;
};

/** W2-T2: opens a photo for an active member of its family; 404 otherwise. */
@Injectable()
export class GetMediaUseCase {
  constructor(
    private readonly familyAccess: FamilyAccessPolicy,
    private readonly media: MediaRepository,
    private readonly storage: FileStorage
  ) {}

  async execute(callerId: string, mediaId: string): Promise<MediaDownload> {
    const record = await this.familyAccess.requireAccessible(
      this.media.findForActiveMember(mediaId, callerId)
    );
    const content = await this.storage.open(record.storageKey);
    if (!content) throw new NotFoundError("Not found");
    return {
      mimeType: record.mimeType,
      sizeBytes: record.sizeBytes,
      content,
    };
  }
}
