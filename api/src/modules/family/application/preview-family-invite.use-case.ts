import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import {
  ConflictError,
  GoneError,
  NotFoundError,
} from "../../../shared/domain-error.js";
import {
  hashFamilyInviteToken,
  normalizeFamilyInviteToken,
} from "./family-invite-token.js";
import { FamilyInviteRepository } from "./family-invite.repository.js";

class InviteUnavailableError extends GoneError {
  override readonly code = "INVITE_UNAVAILABLE";
}

class InviteAlreadyUsedError extends ConflictError {
  override readonly code = "INVITE_ALREADY_USED";

  constructor() {
    super("Family Invite already used");
  }
}

@Injectable()
export class PreviewFamilyInviteUseCase {
  constructor(
    private readonly invites: FamilyInviteRepository,
    private readonly clock: Clock
  ) {}

  async execute(token: string) {
    const tokenHash = hashFamilyInviteToken(normalizeFamilyInviteToken(token));
    const invite = await this.invites.readInviteForPreview(tokenHash);
    if (!invite) throw new NotFoundError("Not found");
    // Used always conflicts, even for the original claimant (unlike claim retry).
    if (invite.usedAt) throw new InviteAlreadyUsedError();
    if (
      !invite.createdBy ||
      !invite.inviterName ||
      invite.revokedAt ||
      invite.expiresAt <= this.clock.now()
    ) {
      throw new InviteUnavailableError("Family Invite is unavailable");
    }
    return {
      familyName: invite.familyName,
      inviterName: invite.inviterName,
      expiresAt: invite.expiresAt,
    };
  }
}
