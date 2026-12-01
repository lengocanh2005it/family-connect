/**
 * StopShareUseCase – W1-T8
 *
 * Layer: application  (NestJS @Injectable only; NO Prisma/HTTP imports)
 *
 * Business rules enforced here:
 *   1. The share must exist AND belong to the caller (ownerId === callerId).
 *      If the share does not exist, belongs to another user, or belongs to a
 *      different family, return 404 – never leak share existence.
 *      The caller must also still be an active member of the share's family
 *      (FamilyAccessPolicy): an owner who left or was removed gets 404 too.
 *      Their shares are already stopped by member revocation (#171).
 *   2. Idempotent: if the share is already stopped or expired, return success
 *      with the current state (do not raise an error).
 */

import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import { NotFoundError } from "../../../shared/domain-error.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import {
  LocationShareRepository,
  ShareRecord,
} from "./location-share.repository.js";

export interface StopShareCommand {
  /** Taken from the JWT – never from the request body. */
  callerId: string;
  shareId: string;
}

@Injectable()
export class StopShareUseCase {
  constructor(
    private readonly clock: Clock,
    private readonly familyAccess: FamilyAccessPolicy,
    private readonly shares: LocationShareRepository
  ) {}

  async execute(cmd: StopShareCommand): Promise<ShareRecord> {
    const share = await this.shares.findById(cmd.shareId);

    // 404 for non-existent or unauthorised (avoid leaking existence)
    if (!share || share.ownerUserId !== cmd.callerId) {
      throw new NotFoundError("Not found");
    }
    await this.familyAccess.getFamilyForActiveMember(
      cmd.callerId,
      share.familyId
    );

    // Idempotent: already stopped/expired → return current state
    if (share.state !== "ACTIVE") {
      return share;
    }

    return this.shares.stop(cmd.shareId, this.clock.now());
  }
}
