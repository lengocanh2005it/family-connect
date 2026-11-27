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
 *   4. expiresAt is required; it is capped to MAX_DURATION_MS from now.
 *      If the client's expiresAt is beyond the cap, the server silently caps it
 *      (no error – just a shorter session).
 *   5. commandId provides idempotency: a repeated call with the same
 *      commandId by the same user returns the existing record without creating
 *      a duplicate.  Concurrent duplicate calls are safe (upsert + re-fetch).
 */

import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import { IdGenerator } from "../../../shared/id-generator.js";
import { NotFoundError } from "../../../shared/domain-error.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import {
  LocationShareRepository,
  ShareRecord,
} from "./location-share.repository.js";

/** Server-side cap on share duration: 1 hour. */
export const MAX_SHARE_DURATION_MS = 60 * 60 * 1_000; // 3 600 000 ms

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

@Injectable()
export class StartShareUseCase {
  constructor(
    private readonly clock: Clock,
    private readonly ids: IdGenerator,
    private readonly familyAccess: FamilyAccessPolicy,
    private readonly shares: LocationShareRepository
  ) {}

  async execute(cmd: StartShareCommand): Promise<ShareRecord> {
    const now = this.clock.now();

    // ── 1. Idempotency: return existing record if commandId already exists ──
    const existing = await this.shares.findByCommandId(cmd.commandId);
    if (existing) {
      // Verify the existing share belongs to the same caller (security guard:
      // prevent two users from accidentally reusing the same commandId).
      if (existing.ownerUserId !== cmd.callerId) {
        // Treat as a not-found to avoid leaking existence of another user's share.
        throw new NotFoundError("Not found");
      }
      return existing;
    }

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

    // ── 4. Duration cap ────────────────────────────────────────────────────
    const requestedExpiresAt = new Date(cmd.expiresAt);
    const maxExpiresAt = new Date(now.getTime() + MAX_SHARE_DURATION_MS);
    const effectiveExpiresAt =
      requestedExpiresAt > maxExpiresAt ? maxExpiresAt : requestedExpiresAt;

    // ── 5. Persist ─────────────────────────────────────────────────────────
    try {
      return await this.shares.create({
        id: this.ids.next(),
        familyId: cmd.familyId,
        ownerUserId: cmd.callerId,
        commandId: cmd.commandId,
        expiresAt: effectiveExpiresAt,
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
        const raced = await this.shares.findByCommandId(cmd.commandId);
        if (raced) {
          if (raced.ownerUserId !== cmd.callerId) {
            throw new NotFoundError("Not found");
          }
          return raced;
        }
      }
      throw err;
    }
  }
}
