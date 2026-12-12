import { Injectable } from "@nestjs/common";
import { NotFoundError } from "../../../shared/domain-error.js";
import type { ReactionSummary } from "../domain/reaction.js";
import { MomentReactionRepository } from "./moment-reaction.repository.js";
import { MomentRepository } from "./moment.repository.js";

export interface RemoveReactionCommand {
  callerId: string;
  momentId: string;
}

/**
 * DELETE /moments/:id/reaction (W3-H6). Removes the caller's reaction; with no
 * reaction it succeeds and changes nothing. Same access rule as setting one.
 */
@Injectable()
export class RemoveReactionUseCase {
  constructor(
    private readonly moments: MomentRepository,
    private readonly reactions: MomentReactionRepository
  ) {}

  async execute(command: RemoveReactionCommand): Promise<ReactionSummary> {
    const moment = await this.moments.findByIdForActiveMember(
      command.momentId,
      command.callerId
    );
    if (!moment) {
      throw new NotFoundError("Not found");
    }

    await this.reactions.remove(moment.id, command.callerId);
    return this.reactions.summary(moment.id, command.callerId);
  }
}
