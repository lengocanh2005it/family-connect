import { Injectable } from "@nestjs/common";
import { ValidationError } from "../../../shared/domain-error.js";
import { MediaAccess } from "../application/media-access.port.js";

/**
 * Stand-in until media storage exists. TODO(#32): bind the media module's
 * adapter instead; until then every PHOTO message is rejected with 400.
 */
@Injectable()
export class UnavailableMediaAccess extends MediaAccess {
  assertAttachable(): Promise<void> {
    return Promise.reject(
      new ValidationError("Photo messages are not available yet")
    );
  }
}
