import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import { IdGenerator } from "../../../shared/id-generator.js";
import { ValidationError } from "../../../shared/domain-error.js";
import {
  DeletionRequestRecord,
  MyActiveShare,
  PrivacyRepository,
} from "./privacy.repository.js";

export const MAX_DELETION_REASON = 500;

/** W3-N1 (F22): my active shares and who can see my location through each. */
@Injectable()
export class GetMyPrivacyUseCase {
  constructor(
    private readonly privacy: PrivacyRepository,
    private readonly clock: Clock
  ) {}

  async execute(profileId: string): Promise<{ shares: MyActiveShare[] }> {
    const shares = await this.privacy.listMyActiveShares(
      profileId,
      this.clock.now()
    );
    return { shares };
  }
}

/**
 * W3-N1 (F22): stores a data deletion request for the caller. Nothing is
 * deleted here; the team processes requests by hand. A repeat while one is
 * PENDING returns the stored request instead of a second one.
 */
@Injectable()
export class RequestDataDeletionUseCase {
  constructor(
    private readonly privacy: PrivacyRepository,
    private readonly clock: Clock,
    private readonly ids: IdGenerator
  ) {}

  async execute(
    profileId: string,
    reason: string | null | undefined
  ): Promise<{ request: DeletionRequestRecord; created: boolean }> {
    const trimmed = reason?.trim() ?? "";
    if (trimmed.length > MAX_DELETION_REASON) throw new ValidationError();
    return this.privacy.createDeletionRequest({
      id: this.ids.next(),
      profileId,
      reason: trimmed.length === 0 ? null : trimmed,
      createdAt: this.clock.now(),
    });
  }
}
