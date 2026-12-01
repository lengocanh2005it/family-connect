import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import { ConflictError, NotFoundError } from "../../../shared/domain-error.js";
import { IdGenerator } from "../../../shared/id-generator.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import { HintPublisher } from "../../realtime/application/hint-publisher.js";
import {
  toCaption,
  toMomentAt,
  toPlace,
  type PlaceInput,
} from "../domain/moment-rules.js";
import { MomentRecord, MomentRepository } from "./moment.repository.js";
import { PhotoOwnership } from "./photo-ownership.port.js";

// Presentation validates the body against the same limits.
export { MAX_CAPTION_LENGTH, MAX_PHOTOS } from "../domain/moment-rules.js";

class RequestIdConflictError extends ConflictError {
  override readonly code = "REQUEST_ID_CONFLICT";
}

export type CreateMomentCommand = {
  /** From the JWT, never from the body. */
  callerId: string;
  familyId: string;
  requestId: string;
  mediaIds: string[];
  caption?: string | null;
  place?: PlaceInput | null;
  momentAt?: Date;
};

/**
 * W2-T4 (F12, F13): posts a moment into a family the caller belongs to.
 * Idempotent by (caller, requestId): a retry returns the first moment and
 * creates nothing. Photos must be the caller's own uploads to that family.
 */
@Injectable()
export class CreateMomentUseCase {
  constructor(
    private readonly familyAccess: FamilyAccessPolicy,
    private readonly moments: MomentRepository,
    private readonly photos: PhotoOwnership,
    private readonly ids: IdGenerator,
    private readonly clock: Clock,
    private readonly hints: HintPublisher
  ) {}

  async execute(
    command: CreateMomentCommand
  ): Promise<{ moment: MomentRecord; created: boolean }> {
    const { callerId, familyId, mediaIds } = command;
    // Membership first: an outsider learns nothing from the rest of the body.
    await this.familyAccess.getFamilyForActiveMember(callerId, familyId);
    const place = toPlace(command.place);
    const now = this.clock.now();
    const momentAt = toMomentAt(command.momentAt, now);
    for (const mediaId of mediaIds) {
      if (!(await this.photos.isOwnedBy(mediaId, callerId, familyId))) {
        throw new NotFoundError("Not found");
      }
    }

    const { moment, created } = await this.moments.insertOnce({
      id: this.ids.next(),
      familyId,
      authorId: callerId,
      requestId: command.requestId,
      caption: toCaption(command.caption),
      place,
      mediaIds,
      momentAt,
      createdAt: now,
    });
    if (!created) {
      const same =
        moment.familyId === familyId &&
        moment.mediaIds.join() === mediaIds.join();
      if (!same) {
        throw new RequestIdConflictError(
          "Request ID was used for another moment"
        );
      }
      if (moment.deletedAt) throw new NotFoundError("Not found");
    }
    // insertOnce has committed, so a refetch sees the moment. Ids only (#28).
    if (created) {
      this.hints.publishToFamily(familyId, {
        type: "moment.created",
        familyId,
        momentId: moment.id,
        occurredAt: moment.createdAt,
      });
    }
    return { moment, created };
  }
}
