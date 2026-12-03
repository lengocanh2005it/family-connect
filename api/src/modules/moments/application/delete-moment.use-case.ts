import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import { ForbiddenError, NotFoundError } from "../../../shared/domain-error.js";
import { MomentRepository } from "./moment.repository.js";

export interface DeleteMomentCommand {
  callerId: string;
  momentId: string;
}

@Injectable()
export class DeleteMomentUseCase {
  constructor(
    private readonly moments: MomentRepository,
    private readonly clock: Clock
  ) {}

  async execute(command: DeleteMomentCommand): Promise<void> {
    const existing = await this.moments.findByIdForActiveMember(
      command.momentId,
      command.callerId
    );
    if (!existing) {
      throw new NotFoundError("Not found");
    }
    if (existing.authorId !== command.callerId) {
      throw new ForbiddenError("Only the author can delete this moment");
    }
    await this.moments.softDelete(command.momentId, this.clock.now());
  }
}
