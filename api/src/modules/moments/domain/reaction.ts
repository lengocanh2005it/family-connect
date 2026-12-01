/** The reactions a member can leave on a moment (F14). */
export const REACTION_TYPES = ["LIKE", "LOVE", "HAHA", "WOW", "SAD"] as const;

export type ReactionType = (typeof REACTION_TYPES)[number];

/** One member's reaction. A member holds at most one per moment. */
export type MomentReaction = { userId: string; type: ReactionType };

export type ReactionSummary = {
  /** Every type is present, 0 when nobody chose it. */
  counts: Record<ReactionType, number>;
  /** The caller's own reaction, or null. */
  mine: ReactionType | null;
};

export function summarizeReactions(
  reactions: readonly MomentReaction[],
  callerId: string
): ReactionSummary {
  const counts = Object.fromEntries(
    REACTION_TYPES.map((type) => [type, 0])
  ) as Record<ReactionType, number>;
  let mine: ReactionType | null = null;
  for (const reaction of reactions) {
    counts[reaction.type] += 1;
    if (reaction.userId === callerId) mine = reaction.type;
  }
  return { counts, mine };
}
