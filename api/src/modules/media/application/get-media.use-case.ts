import { Injectable } from "@nestjs/common";
import type { Readable } from "node:stream";
import { NotFoundError } from "../../../shared/domain-error.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import type { ImageMimeType } from "../domain/image-type.js";
import { AttachmentAccessRegistry } from "./attachment-access.js";
import { FileStorage, MediaRepository } from "./media.ports.js";

export type MediaDownload = {
  mimeType: ImageMimeType;
  sizeBytes: number;
  content: Readable;
};

/**
 * W2-T2, #42: opens a photo. The reader must be an active member of its
 * family, and then:
 * - attached (for example to a chat message): the attaching module decides,
 *   so a DM photo is only for the DM's participants;
 * - not attached yet: only the uploader.
 * Everyone else gets the same 404 as for an unknown id.
 */
@Injectable()
export class GetMediaUseCase {
  constructor(
    private readonly familyAccess: FamilyAccessPolicy,
    private readonly media: MediaRepository,
    private readonly storage: FileStorage,
    private readonly attachments: AttachmentAccessRegistry
  ) {}

  async execute(callerId: string, mediaId: string): Promise<MediaDownload> {
    const record = await this.familyAccess.requireAccessible(
      this.media.findForActiveMember(mediaId, callerId)
    );
    const verdict = await this.attachments.verdict(mediaId, callerId);
    const readable =
      verdict === "ALLOWED" ||
      (verdict === "NOT_ATTACHED" && record.uploaderId === callerId);
    if (!readable) throw new NotFoundError("Not found");
    const content = await this.storage.open(record.storageKey);
    if (!content) throw new NotFoundError("Not found");
    return {
      mimeType: record.mimeType,
      sizeBytes: record.sizeBytes,
      content,
    };
  }
}
