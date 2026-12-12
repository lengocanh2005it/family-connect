import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import { NotFoundError } from "../../../shared/domain-error.js";
import type { ReactionSummary, ReactionType } from "../domain/reaction.js";
import { MomentReactionRepository } from "./moment-reaction.repository.js";
import { MomentRepository } from "./moment.repository.js";

export interface SetReactionCommand {
  callerId: string;
  momentId: string;
  type: ReactionType;
}

/**
 * PUT /moments/:id/reaction (W3-H6). Adds the caller's reaction or changes its
 * type; sending the same type again changes nothing. Only an active member of
 * the moment's family may react: anyone else, and a deleted moment, get 404.
 */
@Injectable()
export class SetReactionUseCase {
  constructor(
    private readonly moments: MomentRepository,
    private readonly reactions: MomentReactionRepository,
    private readonly clock: Clock
  ) {}

  async execute(command: SetReactionCommand): Promise<ReactionSummary> {
    const moment = await this.moments.findByIdForActiveMember(
      command.momentId,
      command.callerId
    );
    if (!moment) {
      throw new NotFoundError("Not found");
    }

    await this.reactions.set({
      momentId: moment.id,
      userId: command.callerId,
      type: command.type,
      now: this.clock.now(),
    });
    return this.reactions.summary(moment.id, command.callerId);
  }
}
