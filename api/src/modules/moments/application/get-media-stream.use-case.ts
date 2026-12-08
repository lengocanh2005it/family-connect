import { Injectable } from "@nestjs/common";
import type { Readable } from "node:stream";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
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
    private readonly mediaStorage: MediaStoragePort
  ) {}

  async execute(query: GetMediaStreamQuery): Promise<MediaStreamResult> {
    const media = await this.familyAccess.requireAccessible(
      this.mediaRepo.findForActiveMember(query.mediaId, query.callerId)
    );

    const stream = await this.mediaStorage.openReadStream(media.storagePath);
    return {
      stream,
      mimeType: media.mimeType,
      sizeBytes: media.sizeBytes,
    };
  }
}
