import { Injectable } from "@nestjs/common";
import { MediaAttachments } from "../../media/application/media-attachments.js";
import { PhotoOwnership } from "../application/photo-ownership.port.js";

/** PhotoOwnership backed by the media module's exported MediaAttachments. */
@Injectable()
export class MediaModulePhotos extends PhotoOwnership {
  constructor(private readonly media: MediaAttachments) {
    super();
  }

  isOwnedBy(mediaId: string, uploaderId: string, familyId: string) {
    return this.media.isOwnedBy(mediaId, uploaderId, familyId);
  }
}
