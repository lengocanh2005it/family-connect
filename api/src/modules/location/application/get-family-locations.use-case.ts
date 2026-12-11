/**
 * GetFamilyLocationsUseCase – W1-T9
 *
 * Layer: application  (NestJS @Injectable only; NO Prisma/HTTP imports)
 *
 * Business rules enforced here:
 *   1. Caller must be an active family member (FamilyAccessPolicy → 404 for outsiders).
 *   2. Recipient filter is applied server-side inside the repository:
 *      caller sees their own shares and shares visible to them through the audience.
 *   3. Freshness is computed from the domain's computeLocationFreshness(), which
 *      uses server-side received_at – never the client's captured_at.
 *   4. Visible ended shares return SHARING_OFF with all sample fields null.
 */

import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import { LocationShareRepository } from "./location-share.repository.js";
import {
  computeLocationFreshness,
  FreshnessStatus,
} from "../domain/location-freshness.js";
import { getShareStatus, ShareSession } from "../domain/share-session.js";
import type { ShareSessionId, ShareStatus } from "../domain/share-session.js";

export interface MemberLocationResult {
  userId: string;
  shareId: string;
  status: ShareStatus;
  expiresAt: string;
  lat: number | null;
  lon: number | null;
  accuracy: number | null;
  capturedAt: string | null;
  receivedAt: string | null;
  freshness: FreshnessStatus;
  accuracyLow: boolean;
  batteryPct: number | null;
  statusText: string | null;
  statusEmoji: string | null;
  statusExpiresAt: string | null;
}

export interface GetFamilyLocationsResult {
  familyId: string;
  serverTime: string;
  members: MemberLocationResult[];
}

@Injectable()
export class GetFamilyLocationsUseCase {
  constructor(
    private readonly clock: Clock,
    private readonly familyAccess: FamilyAccessPolicy,
    private readonly shares: LocationShareRepository
  ) {}

  async execute(
    callerId: string,
    familyId: string
  ): Promise<GetFamilyLocationsResult> {
    // ── 1. Membership check (throws NotFoundError for outsiders) ─────────────
    await this.familyAccess.getFamilyForActiveMember(callerId, familyId);

    // ── 2. Load visible shares + their latest samples ─────────────────────────
    const now = this.clock.now();
    const shareEntries = await this.shares.listFamilySharesForRecipient(
      familyId,
      callerId,
      now
    );

    // ── 3. Build result per sharing member ───────────────────────────────────
    const members: MemberLocationResult[] = shareEntries.map((entry) => {
      const { share, latestSample } = entry;

      const session = new ShareSession({
        id: share.id as ShareSessionId,
        ownerId: share.ownerUserId,
        familyId: share.familyId,
        expiresAt: share.expiresAt,
        revokedAt: share.revokedAt,
      });

      const lifecycle = getShareStatus(share, now);
      const { status, accuracyLow } =
        lifecycle === "ACTIVE"
          ? computeLocationFreshness({
              now,
              session,
              sample: latestSample
                ? {
                    receivedAt: latestSample.receivedAt,
                    capturedAt: latestSample.capturedAt,
                    accuracyMeters: latestSample.accuracyM,
                  }
                : null,
            })
          : { status: FreshnessStatus.SHARING_OFF, accuracyLow: false };
      const visibleSample =
        status === FreshnessStatus.SHARING_OFF ? null : latestSample;
      const quick =
        entry.quickStatus?.statusExpiresAt &&
        entry.quickStatus.statusExpiresAt > now
          ? entry.quickStatus
          : null;

      return {
        userId: share.ownerUserId,
        shareId: share.id,
        status: lifecycle,
        expiresAt: share.expiresAt.toISOString(),
        lat: visibleSample?.lat ?? null,
        lon: visibleSample?.lon ?? null,
        accuracy: visibleSample?.accuracyM ?? null,
        capturedAt: visibleSample?.capturedAt.toISOString() ?? null,
        receivedAt: visibleSample?.receivedAt.toISOString() ?? null,
        freshness: status,
        accuracyLow,
        batteryPct: visibleSample?.batteryPct ?? null,
        statusText: quick?.statusText ?? null,
        statusEmoji: quick?.statusEmoji ?? null,
        statusExpiresAt: quick?.statusExpiresAt
          ? quick.statusExpiresAt.toISOString()
          : null,
      };
    });

    return { familyId, serverTime: now.toISOString(), members };
  }
}
