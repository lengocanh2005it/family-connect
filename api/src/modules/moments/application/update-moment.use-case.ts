import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import {
  ForbiddenError,
  NotFoundError,
  ValidationError,
} from "../../../shared/domain-error.js";
import {
  MOMENT_CAPTION_MAX_LENGTH,
  MOMENT_PLACE_NAME_MAX_LENGTH,
  normalizeOptionalText,
  validateCoordinates,
} from "../domain/moment-rules.js";
import {
  MomentRecord,
  MomentRepository,
  UpdateMomentData,
} from "./moment.repository.js";

export interface UpdateMomentCommand {
  callerId: string;
  momentId: string;
  caption?: string | null;
  placeName?: string | null;
  lat?: number | null;
  lon?: number | null;
  momentAt?: Date;
}

@Injectable()
export class UpdateMomentUseCase {
  constructor(
    private readonly moments: MomentRepository,
    private readonly clock: Clock
  ) {}

  async execute(command: UpdateMomentCommand): Promise<MomentRecord> {
    const existing = await this.moments.findByIdForActiveMember(
      command.momentId,
      command.callerId
    );
    if (!existing) {
      throw new NotFoundError("Not found");
    }
    if (existing.authorId !== command.callerId) {
      throw new ForbiddenError("Only the author can edit this moment");
    }

    const updateData: UpdateMomentData = { updatedAt: this.clock.now() };
    if (command.caption !== undefined) {
      updateData.caption = normalizeOptionalText(
        command.caption,
        MOMENT_CAPTION_MAX_LENGTH,
        "caption"
      );
    }

    const resultingCaption =
      updateData.caption !== undefined ? updateData.caption : existing.caption;
    if (resultingCaption === null && existing.media.length === 0) {
      throw new ValidationError("Moment must include a caption or media");
    }
    if (command.placeName !== undefined) {
      updateData.placeName = normalizeOptionalText(
        command.placeName,
        MOMENT_PLACE_NAME_MAX_LENGTH,
        "placeName"
      );
    }
    if (command.lat !== undefined || command.lon !== undefined) {
      const { lat, lon } = validateCoordinates(
        command.lat === undefined ? existing.lat : command.lat,
        command.lon === undefined ? existing.lon : command.lon
      );
      updateData.lat = lat;
      updateData.lon = lon;
    }
    if (command.momentAt !== undefined) {
      updateData.momentAt = command.momentAt;
    }

    return this.moments.update(command.momentId, updateData);
  }
}
