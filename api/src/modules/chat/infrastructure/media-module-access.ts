import { Injectable } from "@nestjs/common";
import { MediaRepository } from "../../moments/application/media.repository.js";
import { MediaAccess } from "../application/media-access.port.js";

@Injectable()
export class MediaModuleAccess extends MediaAccess {
  constructor(private readonly media: MediaRepository) {
    super();
  }

  isOwnedBy(mediaId: string, uploaderId: string, familyId: string) {
    return this.media.isOwnedBy(mediaId, uploaderId, familyId);
  }
}
