import { Injectable } from "@nestjs/common";
import { NotFoundError } from "../../../shared/domain-error.js";
import { MediaAttachments } from "../../media/application/media-attachments.js";
import { MediaAccess } from "../application/media-access.port.js";

/**
 * MediaAccess backed by the media module's application service (#32). A
 * photo may be attached only by the member who uploaded it, and only in a
 * conversation of the family it was uploaded to. Every other case is the same
 * 404, so a guessed media id reveals nothing.
 */
@Injectable()
export class MediaModuleAccess extends MediaAccess {
  constructor(private readonly attachments: MediaAttachments) {
    super();
  }

  async assertAttachable(
    mediaId: string,
    uploaderId: string,
    familyId: string
  ): Promise<void> {
    if (!(await this.attachments.isOwnedBy(mediaId, uploaderId, familyId)))
      throw new NotFoundError("Not found");
  }
}
