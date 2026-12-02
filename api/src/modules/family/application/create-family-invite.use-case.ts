import { Injectable } from "@nestjs/common";
import { randomBytes } from "node:crypto";
import { Clock } from "../../../shared/clock.js";
import {
  ForbiddenError,
  ValidationError,
} from "../../../shared/domain-error.js";
import { TransactionRunner } from "../../../shared/transaction-runner.js";
import { FamilyAccessPolicy } from "./family-access.policy.js";
import {
  familyInviteTokenAlphabet,
  familyInviteTokenLength,
  hashFamilyInviteToken,
} from "./family-invite-token.js";
import { FamilyInviteRepository } from "./family-invite.repository.js";

export const familyInviteTtl = { min: 60, default: 900, max: 3600 } as const;

function generateToken(): string {
  let random = BigInt(`0x${randomBytes(10).toString("hex")}`);
  let token = "";
  for (let index = 0; index < familyInviteTokenLength; index++) {
    token = familyInviteTokenAlphabet[Number(random & 31n)] + token;
    random >>= 5n;
  }
  return token;
}

@Injectable()
export class CreateFamilyInviteUseCase {
  constructor(
    private readonly invites: FamilyInviteRepository,
    private readonly transactions: TransactionRunner,
    private readonly access: FamilyAccessPolicy,
    private readonly clock: Clock
  ) {}

  execute(
    profileId: string,
    familyId: string,
    ttl: unknown = familyInviteTtl.default
  ) {
    if (
      typeof ttl !== "number" ||
      !Number.isInteger(ttl) ||
      ttl < familyInviteTtl.min ||
      ttl > familyInviteTtl.max
    ) {
      throw new ValidationError();
    }
    return this.transactions.run(
      async (tx) => {
        const role = await this.access.requireAccessible(
          this.invites.lockActiveMemberRole(tx, familyId, profileId)
        );
        if (role !== "OWNER") throw new ForbiddenError("Family Owner required");

        const token = generateToken();
        const tokenHash = hashFamilyInviteToken(token);
        const expiresAt = new Date(this.clock.now().getTime() + ttl * 1000);
        await this.invites.insertInvite(tx, {
          familyId,
          profileId,
          tokenHash,
          expiresAt,
        });
        return { token, expiresAt };
      },
      { isolationLevel: "ReadCommitted" }
    );
  }
}
