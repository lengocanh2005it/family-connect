/**
 * Set/ClearMemberStatusUseCase – Quick Status (F27, #253).
 *
 * A member sets only their own short-lived status shown on member lists and
 * cards. The text is display text only: this use-case never reads location
 * data or sharing state. Expiry is computed here from the injected Clock;
 * reads filter expired statuses at read time (no cleanup job — the next PUT
 * overwrites and rejoin clears the columns).
 */
import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import { ValidationError } from "../../../shared/domain-error.js";
import { TransactionRunner } from "../../../shared/transaction-runner.js";
import { FamilyAccessPolicy } from "./family-access.policy.js";
import { FamilyManagementRepository } from "./family-management.repository.js";

export type SetMemberStatusCommand = {
  text: string;
  emoji?: string | null;
  ttlSeconds: number;
};

export type MemberStatusResult = {
  statusText: string;
  statusEmoji: string | null;
  statusExpiresAt: string;
};

const MAX_STATUS_TEXT_LENGTH = 40;
const MAX_STATUS_EMOJI_LENGTH = 32;
const MIN_TTL_SECONDS = 60;
const MAX_TTL_SECONDS = 86_400;

@Injectable()
export class SetMemberStatusUseCase {
  constructor(
    private readonly families: FamilyManagementRepository,
    private readonly access: FamilyAccessPolicy,
    private readonly transactions: TransactionRunner,
    private readonly clock: Clock
  ) {}

  async execute(
    profileId: string,
    familyId: string,
    command: SetMemberStatusCommand
  ): Promise<MemberStatusResult> {
    const statusText = command.text.trim();
    if (!statusText || statusText.length > MAX_STATUS_TEXT_LENGTH) {
      throw new ValidationError();
    }
    const statusEmoji = command.emoji?.trim() || null;
    if (statusEmoji && statusEmoji.length > MAX_STATUS_EMOJI_LENGTH) {
      throw new ValidationError();
    }
    if (
      !Number.isInteger(command.ttlSeconds) ||
      command.ttlSeconds < MIN_TTL_SECONDS ||
      command.ttlSeconds > MAX_TTL_SECONDS
    ) {
      throw new ValidationError();
    }
    const statusExpiresAt = new Date(
      this.clock.now().getTime() + command.ttlSeconds * 1000
    );
    await this.transactions.run(
      async (tx) => {
        await this.access.requireActiveMembersInTransaction(tx, familyId, [
          profileId,
        ]);
        await this.families.setMemberStatus(tx, familyId, profileId, {
          statusText,
          statusEmoji,
          statusExpiresAt,
        });
      },
      { isolationLevel: "ReadCommitted" }
    );
    return {
      statusText,
      statusEmoji,
      statusExpiresAt: statusExpiresAt.toISOString(),
    };
  }
}

@Injectable()
export class ClearMemberStatusUseCase {
  constructor(
    private readonly families: FamilyManagementRepository,
    private readonly access: FamilyAccessPolicy,
    private readonly transactions: TransactionRunner
  ) {}

  async execute(profileId: string, familyId: string): Promise<void> {
    await this.transactions.run(
      async (tx) => {
        await this.access.requireActiveMembersInTransaction(tx, familyId, [
          profileId,
        ]);
        await this.families.clearMemberStatus(tx, familyId, profileId);
      },
      { isolationLevel: "ReadCommitted" }
    );
  }
}
