/**
 * StartShareUseCase – W1-T6
 *
 * Layer: application  (NestJS @Injectable only; NO Prisma/HTTP imports)
 *
 * Business rules enforced here:
 *   1. The share is ALWAYS for the authenticated caller (userId from JWT).
 *   2. The caller must be an active member of the family
 *      (delegated to FamilyAccessPolicy → throws NotFoundError for outsiders).
 *   3. When explicit recipients are provided, every one must be an active
 *      family member; otherwise → ValidationError.
 *   4. A new share requires a valid future expiry and preserves that time
 *      without a duration cap. The owner can stop sharing earlier.
 *   5. commandId provides idempotency: a repeated call with the same
 *      commandId by the same user returns the existing record without creating
 *      a duplicate.  Concurrent duplicate calls are safe (upsert + re-fetch).
 *      A replay re-checks membership of the share's family first (404), then
 *      compares familyId, expiry and recipients with the stored share; any
 *      difference is 409 COMMAND_ID_CONFLICT, like POST /families.
 */

import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import { IdGenerator } from "../../../shared/id-generator.js";
import {
  ConflictError,
  NotFoundError,
  ValidationError,
} from "../../../shared/domain-error.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import {
  LocationShareRepository,
  ShareRecord,
} from "./location-share.repository.js";

export interface StartShareCommand {
  /** Taken from the JWT – never from the request body. */
  callerId: string;
  familyId: string;
  /** ISO-8601 string requested by the client. */
  expiresAt: string;
  /** Client-generated idempotency key. */
  commandId: string;
  /**
   * Explicit recipient user IDs, or omitted / undefined to share with the
   * whole family.
   */
  recipients?: string[];
}

class CommandIdConflictError extends ConflictError {
  override readonly code = "COMMAND_ID_CONFLICT";
}

function sameBody(existing: ShareRecord, cmd: StartShareCommand): boolean {
  const requested = new Set(cmd.recipients ?? []);
  return (
    existing.familyId === cmd.familyId &&
    existing.expiresAt.getTime() === new Date(cmd.expiresAt).getTime() &&
    existing.recipients.length === requested.size &&
    existing.recipients.every((id) => requested.has(id))
  );
}

@Injectable()
export class StartShareUseCase {
  constructor(
    private readonly clock: Clock,
    private readonly ids: IdGenerator,
    private readonly familyAccess: FamilyAccessPolicy,
    private readonly shares: LocationShareRepository
  ) {}

  async execute(cmd: StartShareCommand): Promise<ShareRecord> {
    // ── 1. Idempotency: return existing record if commandId already exists ──
    const existing = await this.shares.findByCommandId(
      cmd.callerId,
      cmd.commandId
    );
    if (existing) return this.replay(existing, cmd);

    // ── 2. Membership check (throws NotFoundError for outsiders) ───────────
    await this.familyAccess.getFamilyForActiveMember(
      cmd.callerId,
      cmd.familyId
    );

    // ── 3. Recipient validation ────────────────────────────────────────────
    let visibilityMode: "FAMILY" | "RECIPIENTS" = "FAMILY";
    let resolvedRecipients: string[] = [];

    if (cmd.recipients && cmd.recipients.length > 0) {
      visibilityMode = "RECIPIENTS";
      const members = await this.shares.listActiveFamilyMembers(cmd.familyId);
      const memberSet = new Set(members.map((m) => m.userId));

      const unknownRecipients = cmd.recipients.filter((r) => !memberSet.has(r));
      if (unknownRecipients.length > 0) {
        throw new NotFoundError(
          `Recipients not in family: ${unknownRecipients.join(", ")}`
        );
      }

      // Deduplicate to prevent duplicate (share_id, recipient_user_id) rows on insert.
      resolvedRecipients = [...new Set(cmd.recipients)];
    }

    // ── 4. Expiry for new shares ──────────────────────────────────────────
    const now = this.clock.now();
    const expiresAt = new Date(cmd.expiresAt);
    if (Number.isNaN(expiresAt.getTime()) || expiresAt <= now) {
      throw new ValidationError();
    }

    // ── 5. Persist ─────────────────────────────────────────────────────────
    try {
      return await this.shares.create({
        id: this.ids.next(),
        familyId: cmd.familyId,
        ownerUserId: cmd.callerId,
        commandId: cmd.commandId,
        expiresAt,
        startedAt: now,
        visibilityMode,
        recipients: resolvedRecipients,
      });
    } catch (err: unknown) {
      // Race condition: another concurrent request already inserted the same
      // commandId between our findByCommandId and the create call.
      // Apply the SAME ownership check as the non-race path: if the winning
      // insert belongs to a different user (two users racing the same commandId),
      // return 404 rather than leaking the other user's share.
      if (err instanceof Error && err.message === "COMMAND_ID_CONFLICT") {
        const raced = await this.shares.findByCommandId(
          cmd.callerId,
          cmd.commandId
        );
        if (raced) return this.replay(raced, cmd);
      }
      throw err;
    }
  }

  private async replay(
    existing: ShareRecord,
    cmd: StartShareCommand
  ): Promise<ShareRecord> {
    // Another user's commandId, or a family the caller has left: 404, so the
    // response never reveals the share or its body.
    if (existing.ownerUserId !== cmd.callerId) {
      throw new NotFoundError("Not found");
    }
    await this.familyAccess.getFamilyForActiveMember(
      cmd.callerId,
      existing.familyId
    );
    if (!sameBody(existing, cmd)) {
      throw new CommandIdConflictError(
        "Command ID was used with a different request"
      );
    }
    return existing;
  }
}
