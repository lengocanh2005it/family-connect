import { Injectable } from "@nestjs/common";
import { MediaRepository } from "./media.ports.js";

/**
 * What other modules (chat, later Moments) may ask about an uploaded photo.
 * Exported by MediaModule; callers never touch media tables or files.
 */
@Injectable()
export class MediaAttachments {
  constructor(private readonly media: MediaRepository) {}

  /**
   * True when `uploaderId` uploaded `mediaId` into `familyId` and is still an
   * active member of that family. Anything else (unknown id, someone else's
   * photo, another family's photo) is false, with no way to tell them apart.
   */
  async isOwnedBy(
    mediaId: string,
    uploaderId: string,
    familyId: string
  ): Promise<boolean> {
    const media = await this.media.findForActiveMember(mediaId, uploaderId);
    return media?.uploaderId === uploaderId && media.familyId === familyId;
  }
}
