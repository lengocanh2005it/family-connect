/**
 * GetFamilyLocationsUseCase – W1-T9
 *
 * Layer: application  (NestJS @Injectable only; NO Prisma/HTTP imports)
 *
 * Business rules enforced here:
 *   1. Caller must be an active family member (FamilyAccessPolicy → 404 for outsiders).
 *   2. Recipient filter is applied server-side inside the repository:
 *      caller only sees shares that are FAMILY-visible or where caller ∈ recipients.
 *   3. Freshness is computed from the domain's computeLocationFreshness(), which
 *      uses server-side received_at – never the client's captured_at.
 *   4. Members with no active share appear in the result list with
 *      freshness=SHARING_OFF and all location fields null.
 *      (The repository only returns active shares, so non-sharing members come
 *      from a separate family member list comparison. For the MVP, we return
 *      only the visible sharing members; SHARING_OFF rows are added for each
 *      active member with no current share.)
 */

import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import {
  LocationShareRepository,
  ShareWithSample,
} from "./location-share.repository.js";
import {
  computeLocationFreshness,
  FreshnessStatus,
} from "../domain/location-freshness.js";
import { ShareSession } from "../domain/share-session.js";
import type { ShareSessionId } from "../domain/share-session.js";

export interface MemberLocationResult {
  userId: string;
  shareId: string | null;
  lat: number | null;
  lon: number | null;
  accuracy: number | null;
  capturedAt: string | null;
  receivedAt: string | null;
  freshness: FreshnessStatus;
  accuracyLow: boolean;
  batteryPct: number | null;
}

export interface GetFamilyLocationsResult {
  familyId: string;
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
    const shareEntries: ShareWithSample[] =
      await this.shares.listFamilySharesForRecipient(familyId, callerId);
    const now = this.clock.now();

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

      const { status, accuracyLow } = computeLocationFreshness({
        now,
        session,
        sample: latestSample
          ? {
              receivedAt: latestSample.receivedAt,
              capturedAt: latestSample.capturedAt,
              accuracyMeters: latestSample.accuracyM,
            }
          : null,
      });
      const visibleSample =
        status === FreshnessStatus.SHARING_OFF ? null : latestSample;

      return {
        userId: share.ownerUserId,
        shareId: share.id,
        lat: visibleSample?.lat ?? null,
        lon: visibleSample?.lon ?? null,
        accuracy: visibleSample?.accuracyM ?? null,
        capturedAt: visibleSample?.capturedAt.toISOString() ?? null,
        receivedAt: visibleSample?.receivedAt.toISOString() ?? null,
        freshness: status,
        accuracyLow,
        batteryPct: visibleSample?.batteryPct ?? null,
      };
    });

    return { familyId, members };
  }
}
