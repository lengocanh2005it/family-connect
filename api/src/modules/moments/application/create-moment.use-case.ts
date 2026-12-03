import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import {
  ConflictError,
  ForbiddenError,
  NotFoundError,
  ValidationError,
} from "../../../shared/domain-error.js";
import { IdGenerator } from "../../../shared/id-generator.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import {
  MOMENT_CAPTION_MAX_LENGTH,
  MOMENT_PLACE_NAME_MAX_LENGTH,
  deduplicateMediaIds,
  normalizeOptionalText,
  validateCoordinates,
} from "../domain/moment-rules.js";
import { MomentRecord, MomentRepository } from "./moment.repository.js";

export interface CreateMomentCommand {
  callerId: string;
  familyId: string;
  requestId: string;
  caption?: string | null;
  mediaIds?: readonly string[];
  placeName?: string | null;
  lat?: number | null;
  lon?: number | null;
  momentAt?: Date;
}

export interface CreateMomentResult {
  moment: MomentRecord;
  created: boolean;
}

@Injectable()
export class CreateMomentUseCase {
  constructor(
    private readonly moments: MomentRepository,
    private readonly access: FamilyAccessPolicy,
    private readonly clock: Clock,
    private readonly idGen: IdGenerator
  ) {}

  async execute(command: CreateMomentCommand): Promise<CreateMomentResult> {
    await this.access.getFamilyForActiveMember(
      command.callerId,
      command.familyId
    );

    const existing = await this.moments.findByAuthorAndRequestId(
      command.callerId,
      command.requestId
    );
    if (existing) {
      if (
        existing.familyId !== command.familyId ||
        existing.deletedAt !== null
      ) {
        throw new ConflictError("Request ID was already used");
      }
      return { moment: existing, created: false };
    }

    const caption = normalizeOptionalText(
      command.caption,
      MOMENT_CAPTION_MAX_LENGTH,
      "caption"
    );
    const placeName = normalizeOptionalText(
      command.placeName,
      MOMENT_PLACE_NAME_MAX_LENGTH,
      "placeName"
    );
    const { lat, lon } = validateCoordinates(command.lat, command.lon);
    const mediaIds = deduplicateMediaIds(command.mediaIds);

    if (caption === null && mediaIds.length === 0) {
      throw new ValidationError("Moment must include a caption or media");
    }

    if (mediaIds.length > 0) {
      const foundMedia = await this.moments.findMediaObjectsByIds(mediaIds);
      const byId = new Map(foundMedia.map((m) => [m.id, m]));
      for (const mediaId of mediaIds) {
        const media = byId.get(mediaId);
        if (!media || media.familyId !== command.familyId) {
          throw new NotFoundError("Media not found");
        }
        if (media.uploaderId !== command.callerId) {
          throw new ForbiddenError("You do not own all attached media");
        }
      }
    }

    const now = this.clock.now();
    const momentAt = command.momentAt ?? now;

    try {
      const created = await this.moments.create({
        id: this.idGen.next(),
        familyId: command.familyId,
        authorId: command.callerId,
        requestId: command.requestId,
        caption,
        placeName,
        lat,
        lon,
        momentAt,
        now,
        mediaIds,
      });
      return { moment: created, created: true };
    } catch (error) {
      if (error instanceof Error && error.message === "REQUEST_ID_CONFLICT") {
        const retried = await this.moments.findByAuthorAndRequestId(
          command.callerId,
          command.requestId
        );
        if (
          retried &&
          retried.familyId === command.familyId &&
          retried.deletedAt === null
        ) {
          return { moment: retried, created: false };
        }
        throw new ConflictError("Request ID was already used");
      }
      throw error;
    }
  }
}
