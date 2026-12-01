/**
 * UpdateShareUseCase – W2-T1
 *
 * Layer: application (NestJS @Injectable only; NO Prisma/HTTP imports)
 *
 * Business rules enforced here:
 *   1. Ownership & existence: share must exist AND belong to callerId
 *      (ownerUserId === callerId). Non-existent or foreign shares → NotFoundError (404).
 *   2. Caller must still be an active member of the share's family
 *      (FamilyAccessPolicy → NotFoundError for inactive/removed members).
 *   3. ShareSession must be active at Clock.now():
 *      - Revoked / STOPPED → GoneError (410)
 *      - Expired / EXPIRED → GoneError (410)
 *   4. Visibility & recipient transitions:
 *      - FAMILY: clears all explicit recipients; rejects non-empty recipients.
 *      - RECIPIENTS: requires at least one recipient, all of whom must be active
 *        members of the share's family (NotFoundError if any recipient is not).
 *   5. Atomic update of visibility_mode and location_share_recipients inside
 *      TransactionRunner.
 */

import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import {
  GoneError,
  NotFoundError,
  ValidationError,
} from "../../../shared/domain-error.js";
import { TransactionRunner } from "../../../shared/transaction-runner.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import { ShareSession, type ShareSessionId } from "../domain/share-session.js";
import {
  LocationShareRepository,
  ShareRecord,
} from "./location-share.repository.js";

export type VisibilityMode = "FAMILY" | "RECIPIENTS";

export interface UpdateShareCommand {
  /** Taken from the JWT – never from the request body. */
  callerId: string;
  shareId: string;
  visibilityMode?: VisibilityMode;
  recipients?: string[];
}

@Injectable()
export class UpdateShareUseCase {
  constructor(
    private readonly clock: Clock,
    private readonly familyAccess: FamilyAccessPolicy,
    private readonly shares: LocationShareRepository,
    private readonly transactions: TransactionRunner
  ) {}

  async execute(cmd: UpdateShareCommand): Promise<ShareRecord> {
    // ── 1. Load share & ownership check ────────────────────────────────────
    const share = await this.shares.findById(cmd.shareId);
    if (!share || share.ownerUserId !== cmd.callerId) {
      throw new NotFoundError("Not found");
    }

    // ── 2. Active family membership check ──────────────────────────────────
    await this.familyAccess.getFamilyForActiveMember(
      cmd.callerId,
      share.familyId
    );

    // ── 3. Session state via domain object ─────────────────────────────────
    this.assertActiveShare(share);

    // ── 4. Resolve target visibilityMode & validate explicit recipients ────
    if (cmd.visibilityMode === undefined && cmd.recipients === undefined) {
      return share;
    }

    const targetMode: VisibilityMode = cmd.visibilityMode ?? "RECIPIENTS";
    let resolvedRecipients: string[] | undefined;

    if (targetMode === "FAMILY") {
      if (cmd.recipients && cmd.recipients.length > 0) {
        throw new ValidationError(
          "recipients must be empty or omitted when visibilityMode is FAMILY"
        );
      }
      resolvedRecipients = [];
    } else if (cmd.recipients !== undefined) {
      if (!Array.isArray(cmd.recipients) || cmd.recipients.length === 0) {
        throw new ValidationError(
          "recipients must not be empty when visibilityMode is RECIPIENTS"
        );
      }

      const members = await this.shares.listActiveFamilyMembers(share.familyId);
      const memberSet = new Set(members.map((m) => m.userId));
      const unknownRecipients = cmd.recipients.filter((r) => !memberSet.has(r));
      if (unknownRecipients.length > 0) {
        throw new NotFoundError(
          `Recipients not in family: ${unknownRecipients.join(", ")}`
        );
      }

      resolvedRecipients = [...new Set(cmd.recipients)];
    }

    // ── 5. Lock share row, recheck lifecycle & persist atomically ──────────
    return this.transactions.run(async (tx) => {
      const locked = await this.shares.findByIdForUpdate(share.id, tx);
      if (!locked || locked.ownerUserId !== cmd.callerId) {
        throw new NotFoundError("Not found");
      }

      this.assertActiveShare(locked);

      if (targetMode === "RECIPIENTS" && resolvedRecipients === undefined) {
        if (
          locked.visibilityMode !== "RECIPIENTS" ||
          locked.recipients.length === 0
        ) {
          throw new ValidationError(
            "recipients must be provided when visibilityMode is RECIPIENTS"
          );
        }
      }

      return this.shares.updateRecipients(
        {
          shareId: locked.id,
          visibilityMode: targetMode,
          recipients: resolvedRecipients,
        },
        tx
      );
    });
  }

  private assertActiveShare(share: ShareRecord): void {
    const now = this.clock.now();
    const session = new ShareSession({
      id: share.id as ShareSessionId,
      ownerId: share.ownerUserId,
      familyId: share.familyId,
      expiresAt: share.expiresAt,
      revokedAt: share.revokedAt,
    });

    if (session.isRevoked || share.state === "STOPPED") {
      throw new GoneError("Share has been revoked");
    }
    if (session.isExpired(now) || share.state === "EXPIRED") {
      throw new GoneError("Share has expired");
    }
  }
}
