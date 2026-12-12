import type { ReactionSummary, ReactionType } from "../domain/reaction.js";

export {
  REACTION_TYPES,
  type ReactionCounts,
  type ReactionSummary,
  type ReactionType,
} from "../domain/reaction.js";

export interface SetReactionData {
  momentId: string;
  userId: string;
  type: ReactionType;
  now: Date;
}

/** Storage port for moment reactions (W3-H6). One row per member per moment. */
export abstract class MomentReactionRepository {
  /** Adds the member's reaction or replaces its type. */
  abstract set(data: SetReactionData): Promise<void>;

  /** Removes the member's reaction. No error when there is none. */
  abstract remove(momentId: string, userId: string): Promise<void>;

  /** Counts on the moment and the viewer's own reaction. */
  abstract summary(
    momentId: string,
    viewerId: string
  ): Promise<ReactionSummary>;
}
