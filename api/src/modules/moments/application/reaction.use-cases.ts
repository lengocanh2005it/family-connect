import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import {
  ReactionSummary,
  ReactionType,
  summarizeReactions,
} from "../domain/reaction.js";
import { MomentRepository } from "./moment.repository.js";
import { ReactionRepository } from "./reaction.repository.js";

// Presentation validates and documents the same types.
export {
  REACTION_TYPES,
  summarizeReactions,
  type ReactionSummary,
  type ReactionType,
} from "../domain/reaction.js";

/** 404 for an outsider, a member who left, an unknown or a deleted moment alike. */
function requireMoment(
  familyAccess: FamilyAccessPolicy,
  moments: MomentRepository,
  callerId: string,
  momentId: string
) {
  return familyAccess.requireAccessible(
    moments.findForActiveMember(momentId, callerId)
  );
}

/** The counts after the change, read back as the caller now sees them. */
async function summaryFor(
  familyAccess: FamilyAccessPolicy,
  moments: MomentRepository,
  callerId: string,
  momentId: string
): Promise<ReactionSummary> {
  const moment = await requireMoment(familyAccess, moments, callerId, momentId);
  return summarizeReactions(moment.reactions, callerId);
}

/**
 * W3-H6 (F14): add or change the caller's one reaction on a moment.
 * Idempotent: the same call twice leaves the same state.
 */
@Injectable()
export class SetReactionUseCase {
  constructor(
    private readonly familyAccess: FamilyAccessPolicy,
    private readonly moments: MomentRepository,
    private readonly reactions: ReactionRepository,
    private readonly clock: Clock
  ) {}

  async execute(
    callerId: string,
    momentId: string,
    type: ReactionType
  ): Promise<ReactionSummary> {
    await requireMoment(this.familyAccess, this.moments, callerId, momentId);
    await this.reactions.set(momentId, callerId, type, this.clock.now());
    return summaryFor(this.familyAccess, this.moments, callerId, momentId);
  }
}

/** W3-H6 (F14): remove the caller's reaction. Removing none is fine. */
@Injectable()
export class RemoveReactionUseCase {
  constructor(
    private readonly familyAccess: FamilyAccessPolicy,
    private readonly moments: MomentRepository,
    private readonly reactions: ReactionRepository
  ) {}

  async execute(callerId: string, momentId: string): Promise<ReactionSummary> {
    await requireMoment(this.familyAccess, this.moments, callerId, momentId);
    await this.reactions.remove(momentId, callerId);
    return summaryFor(this.familyAccess, this.moments, callerId, momentId);
  }
}
