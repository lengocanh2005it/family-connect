import type { Readable } from "node:stream";
import { Injectable } from "@nestjs/common";
import { avatarVersion } from "../../../shared/avatar-version.js";
import {
  NotFoundError,
  UnauthorizedError,
  ValidationError,
} from "../../../shared/domain-error.js";
import { detectImageFormat } from "../domain/media-format.js";
import { AvatarRepository } from "./avatar.repository.js";
import { ImageSanitizerPort } from "./image-sanitizer.port.js";
import { MediaStoragePort } from "./media-storage.port.js";

/** Every stored picture is a square JPEG of this size. */
export const AVATAR_SIZE_PX = 512;
export const AVATAR_MIME_TYPE = "image/jpeg";

@Injectable()
export class SetAvatarUseCase {
  constructor(
    private readonly sanitizer: ImageSanitizerPort,
    private readonly storage: MediaStoragePort,
    private readonly avatars: AvatarRepository
  ) {}

  async execute(profileId: string, buffer: Buffer): Promise<string> {
    if (!detectImageFormat(buffer)) {
      throw new ValidationError(
        "Unsupported image format. Allowed formats: JPEG, PNG, WebP"
      );
    }
    const image = await this.sanitizer.sanitize(
      buffer,
      AVATAR_MIME_TYPE,
      AVATAR_SIZE_PX
    );
    const path = await this.storage.save(image.buffer, "jpg");
    try {
      if (!(await this.avatars.replace(profileId, path))) {
        throw new UnauthorizedError();
      }
    } catch (error) {
      await this.storage.delete(path).catch(() => undefined);
      throw error;
    }
    return avatarVersion(path)!;
  }
}

@Injectable()
export class RemoveAvatarUseCase {
  constructor(private readonly avatars: AvatarRepository) {}

  async execute(profileId: string): Promise<void> {
    if (!(await this.avatars.replace(profileId, null))) {
      throw new UnauthorizedError();
    }
  }
}

@Injectable()
export class GetAvatarUseCase {
  constructor(
    private readonly avatars: AvatarRepository,
    private readonly storage: MediaStoragePort
  ) {}

  async execute(callerId: string, profileId: string): Promise<Readable> {
    const path = await this.avatars.findPathVisibleTo(profileId, callerId);
    if (path === null) throw new NotFoundError("Not found");
    return this.storage.openReadStream(path);
  }
}
