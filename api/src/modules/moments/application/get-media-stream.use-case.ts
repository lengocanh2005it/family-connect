import { Injectable } from "@nestjs/common";
import type { Readable } from "node:stream";
import { NotFoundError } from "../../../shared/domain-error.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import { AttachmentAccessRegistry } from "./attachment-access.js";
import { MediaStoragePort } from "./media-storage.port.js";
import { MediaRepository } from "./media.repository.js";

export interface GetMediaStreamQuery {
  callerId: string;
  mediaId: string;
}

export interface MediaStreamResult {
  stream: Readable;
  mimeType: string;
  sizeBytes: number;
}

@Injectable()
export class GetMediaStreamUseCase {
  constructor(
    private readonly familyAccess: FamilyAccessPolicy,
    private readonly mediaRepo: MediaRepository,
    private readonly mediaStorage: MediaStoragePort,
    private readonly attachments: AttachmentAccessRegistry
  ) {}

  async execute(query: GetMediaStreamQuery): Promise<MediaStreamResult> {
    const media = await this.familyAccess.requireAccessible(
      this.mediaRepo.findForActiveMember(query.mediaId, query.callerId)
    );

    // A chat photo is readable only by the readers of a conversation it was
    // sent in; one attached to nothing is uploader-only. Moment media keeps
    // the family-wide rule.
    const decision = await this.attachments.decide(query.callerId, media.id);
    const allowed =
      decision === "ALLOWED" ||
      (await this.mediaRepo.isAttachedToMoment(media.id)) ||
      (decision === "NOT_ATTACHED" && media.uploaderId === query.callerId);
    if (!allowed) throw new NotFoundError("Not found");

    const stream = await this.mediaStorage.openReadStream(media.storagePath);
    return {
      stream,
      mimeType: media.mimeType,
      sizeBytes: media.sizeBytes,
    };
  }
}
