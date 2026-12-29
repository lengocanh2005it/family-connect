/**
 * StartShareUseCase – W1-T6
 *
 * Layer: application  (NestJS @Injectable only; NO Prisma/HTTP imports)
 *
 * Business rules enforced here:
 *   1. The share is ALWAYS for the authenticated caller (userId from JWT).
 *   2. The caller must be an active member of the family
 *      (delegated to FamilyAccessPolicy → throws NotFoundError for outsiders).
 *   3. When explicit recipients are provided, the list must be non-empty and
 *      every one must be an active family member; otherwise → ValidationError.
 *   4. A new share requires a valid future expiry and preserves that time
 *      without a duration cap. The owner can stop sharing earlier.
 *   5. commandId provides idempotency: a repeated call with the same
 *      commandId by the same user returns the existing record without creating
 *      a duplicate.  Concurrent duplicate calls are safe (upsert + re-fetch).
 *      A replay re-checks membership of the share's family (404 once the
 *      caller left) and answers 409 COMMAND_ID_CONFLICT when familyId or
 *      expiry differ from the stored share (#125). Recipients are not
 *      compared: PATCH and member removal change them after creation.
 */

import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import { IdGenerator } from "../../../shared/id-generator.js";
import {
  ConflictError,
  NotFoundError,
  ValidationError,
} from "../../../shared/domain-error.js";
import { TransactionRunner } from "../../../shared/transaction-runner.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import {
  LocationShareRepository,
  ShareRecord,
} from "./location-share.repository.js";

import { getShareStatus } from "../domain/share-session.js";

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

@Injectable()
export class StartShareUseCase {
  constructor(
    private readonly clock: Clock,
    private readonly ids: IdGenerator,
    private readonly familyAccess: FamilyAccessPolicy,
    private readonly shares: LocationShareRepository,
    private readonly transactions: TransactionRunner
  ) {}

  async execute(cmd: StartShareCommand): Promise<ShareRecord> {
    if (cmd.recipients?.length === 0) {
      throw new ValidationError();
    }

    // ── 1. Idempotency: return existing record if commandId already exists ──
    const existing = await this.shares.findByCommandId(cmd.commandId);
    if (existing) {
      return this.replay(existing, cmd);
    }

    // ── 2-5. Membership, recipients, expiry and persist, serialized with
    // Family lifecycle (#30 review): lock the Family row first and re-check
    // ACTIVE membership inside the transaction, so a concurrent leave/remove
    // either commits first (caller is then inactive → 404, nothing created)
    // or waits, and its revocation stops the share created here. Recipient
    // validation reads under the same Family lock, so membership writes in
    // this Family cannot commit mid-validation. ──
    try {
      return await this.transactions.run(async (tx) => {
        await this.familyAccess.requireActiveMembersInTransaction(
          tx,
          cmd.familyId,
          [cmd.callerId, ...(cmd.recipients ?? [])]
        );

        let visibilityMode: "FAMILY" | "RECIPIENTS" = "FAMILY";
        let resolvedRecipients: string[] = [];

        if (cmd.recipients && cmd.recipients.length > 0) {
          visibilityMode = "RECIPIENTS";
          // Deduplicate to prevent duplicate (share_id, recipient_user_id) rows on insert.
          resolvedRecipients = [
            ...new Set(cmd.recipients.map((id) => id.toLowerCase())),
          ];
        }

        const now = this.clock.now();
        const expiresAt = new Date(cmd.expiresAt);
        if (Number.isNaN(expiresAt.getTime()) || expiresAt <= now) {
          throw new ValidationError();
        }

        return this.shares.create(
          {
            id: this.ids.next(),
            familyId: cmd.familyId,
            ownerUserId: cmd.callerId,
            commandId: cmd.commandId,
            expiresAt,
            startedAt: now,
            visibilityMode,
            recipients: resolvedRecipients,
          },
          tx
        );
      });
    } catch (err: unknown) {
      // Race condition: another concurrent request already inserted the same
      // commandId between our findByCommandId and the create call.
      // Answer it exactly like a sequential retry (see replay).
      if (err instanceof Error && err.message === "COMMAND_ID_CONFLICT") {
        const raced = await this.shares.findByCommandId(cmd.commandId);
        if (raced) {
          return this.replay(raced, cmd);
        }
      }
      throw err;
    }
  }

  /** Answers a retry of a command that already created `share`. */
  private async replay(
    share: ShareRecord,
    cmd: StartShareCommand
  ): Promise<ShareRecord> {
    // Another user's key: 404, so its share's existence never leaks.
    if (share.ownerUserId !== cmd.callerId) {
      throw new NotFoundError("Not found");
    }
    // A caller who left the share's family gets the outsider 404.
    await this.familyAccess.getFamilyForActiveMember(
      cmd.callerId,
      share.familyId
    );
    if (
      // Postgres returns UUIDs in lowercase; the DTO accepts either case.
      share.familyId !== cmd.familyId.toLowerCase() ||
      share.expiresAt.getTime() !== new Date(cmd.expiresAt).getTime()
    ) {
      throw new CommandIdConflictError(
        "Command ID was used with a different familyId or expiry"
      );
    }
    return { ...share, state: getShareStatus(share, this.clock.now()) };
  }
}
