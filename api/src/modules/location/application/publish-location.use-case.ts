/**
 * PublishLocationUseCase – W1-T7
 *
 * Layer: application  (NestJS @Injectable only; NO Prisma/HTTP imports)
 *
 * Business rules enforced here:
 *   1. The share must exist AND belong to the caller (ownerId === callerId),
 *      AND the caller must still be an active member of the share's family
 *      (FamilyAccessPolicy). Non-existent or foreign shares, or an owner who
 *      left or was removed → NotFoundError (404).
 *   2. Session state via ShareSession.isActive(now):
 *      - Revoked  → GoneError (410, code SHARE_REVOKED)
 *      - Expired  → GoneError (410, code SHARE_EXPIRED)
 *   3. Coordinate bounds:  lat ∈ [-90, 90], lon ∈ [-180, 180], accuracy >= 0
 *      (enforced by DTO; also re-checked here for defence-in-depth).
 *   4. capturedAt plausibility: reject samples whose capturedAt is more than
 *      MAX_FUTURE_CAPTURED_AT_MS ahead of the server clock.
 *   5. received_at is ALWAYS Clock.now() – never the client's timestamp.
 *   6. Dedup by (share_id, client_sample_id): return 204 silently (idempotent).
 *   7. Monotonic seq guard: if seq ≤ share.lastSeq, the sample is stale and
 *      is silently ignored (204, no write).  An older seq never overwrites a
 *      newer location.
 */

import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import { IdGenerator } from "../../../shared/id-generator.js";
import {
  NotFoundError,
  GoneError,
  ValidationError,
} from "../../../shared/domain-error.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import { ShareSession } from "../domain/share-session.js";
import {
  LocationShareRepository,
  SampleRecord,
} from "./location-share.repository.js";

/** Maximum tolerated future skew on capturedAt vs server clock (5 minutes). */
const MAX_FUTURE_CAPTURED_AT_MS = 5 * 60 * 1_000;

export interface PublishLocationCommand {
  /** Taken from the JWT – never from the request body. */
  callerId: string;
  shareId: string;
  clientSampleId: string;
  seq: number;
  lat: number;
  lon: number;
  accuracyM: number;
  capturedAt: string; // ISO-8601 from client
  batteryPct?: number;
}

@Injectable()
export class PublishLocationUseCase {
  constructor(
    private readonly clock: Clock,
    private readonly ids: IdGenerator,
    private readonly familyAccess: FamilyAccessPolicy,
    private readonly shares: LocationShareRepository
  ) {}

  /**
   * Returns the accepted SampleRecord, or null when the sample was silently
   * discarded (dedup hit or stale seq).  Callers should return 204 either way.
   */
  async execute(cmd: PublishLocationCommand): Promise<SampleRecord | null> {
    const now = this.clock.now();

    // ── 1. Load share & ownership check ─────────────────────────────────────
    const shareRecord = await this.shares.findById(cmd.shareId);
    if (!shareRecord || shareRecord.ownerUserId !== cmd.callerId) {
      throw new NotFoundError("Not found");
    }
    await this.familyAccess.getFamilyForActiveMember(
      cmd.callerId,
      shareRecord.familyId
    );

    // ── 2. Session state via domain object ───────────────────────────────────
    const session = new ShareSession({
      id: shareRecord.id as import("../domain/share-session.js").ShareSessionId,
      ownerId: shareRecord.ownerUserId,
      familyId: shareRecord.familyId,
      expiresAt: shareRecord.expiresAt,
      revokedAt: shareRecord.revokedAt,
    });

    if (session.isRevoked) {
      throw new GoneError("Share has been revoked");
    }
    if (session.isExpired(now)) {
      throw new GoneError("Share has expired");
    }

    // ── 3. Coordinate & accuracy bounds (defence-in-depth) ──────────────────
    if (
      !Number.isFinite(cmd.lat) ||
      cmd.lat < -90 ||
      cmd.lat > 90 ||
      !Number.isFinite(cmd.lon) ||
      cmd.lon < -180 ||
      cmd.lon > 180
    ) {
      throw new ValidationError("Coordinates out of valid WGS-84 range");
    }
    if (!Number.isFinite(cmd.accuracyM) || cmd.accuracyM < 0) {
      throw new ValidationError("accuracy must be a non-negative number");
    }

    // ── 4. capturedAt plausibility ───────────────────────────────────────────
    const capturedAt = new Date(cmd.capturedAt);
    if (Number.isNaN(capturedAt.getTime())) {
      throw new ValidationError("capturedAt must be a valid ISO-8601 date");
    }
    const aheadMs = capturedAt.getTime() - now.getTime();
    if (aheadMs > MAX_FUTURE_CAPTURED_AT_MS) {
      throw new ValidationError(
        "capturedAt is too far in the future (device clock skew)"
      );
    }

    // ── 5. received_at = server clock (ALWAYS) ───────────────────────────────
    const receivedAt = now;

    // ── 6. Dedup + seq monotonicity via repository (atomic) ─────────────────
    return this.shares.upsertSample({
      id: this.ids.next(),
      shareId: cmd.shareId,
      clientSampleId: cmd.clientSampleId,
      seq: cmd.seq,
      lat: cmd.lat,
      lon: cmd.lon,
      accuracyM: cmd.accuracyM,
      capturedAt,
      receivedAt,
      batteryPct: cmd.batteryPct,
    });
  }
}
