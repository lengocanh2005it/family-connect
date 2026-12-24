import { Injectable } from "@nestjs/common";
import { UnauthorizedError } from "../../../shared/domain-error.js";

export interface OwnProfile {
  id: string;
  email: string;
  displayName: string;
  /** Opaque; changes with every new picture, null without one. */
  avatarVersion: string | null;
}

export abstract class OwnProfileRepository {
  abstract findProfile(profileId: string): Promise<OwnProfile | null>;
  abstract updateDisplayName(
    profileId: string,
    displayName: string
  ): Promise<OwnProfile | null>;
}

@Injectable()
export class GetOwnProfileUseCase {
  constructor(private readonly profiles: OwnProfileRepository) {}

  async execute(profileId: string) {
    const profile = await this.profiles.findProfile(profileId);
    if (!profile) throw new UnauthorizedError();
    return profile;
  }
}

@Injectable()
export class UpdateOwnProfileUseCase {
  constructor(private readonly profiles: OwnProfileRepository) {}

  async execute(profileId: string, displayName: string) {
    const profile = await this.profiles.updateDisplayName(
      profileId,
      displayName
    );
    if (!profile) throw new UnauthorizedError();
    return profile;
  }
}
