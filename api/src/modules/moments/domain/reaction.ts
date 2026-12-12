/**
 * Moment reactions (F14, W3-H6). A member holds at most one reaction per
 * moment; PUT sets or changes it, DELETE removes it.
 */
export const REACTION_TYPES = ["LIKE", "LOVE", "HAHA", "WOW", "SAD"] as const;

export type ReactionType = (typeof REACTION_TYPES)[number];

/** Count per reaction type. Every type is present, 0 when nobody chose it. */
export type ReactionCounts = Record<ReactionType, number>;

export interface ReactionSummary {
  counts: ReactionCounts;
  /** The viewer's own reaction, null when they have none. */
  mine: ReactionType | null;
}

export interface ReactionRow {
  userId: string;
  type: ReactionType;
}

export function emptyReactionCounts(): ReactionCounts {
  return { LIKE: 0, LOVE: 0, HAHA: 0, WOW: 0, SAD: 0 };
}

export function summarizeReactions(
  rows: readonly ReactionRow[],
  viewerId: string
): ReactionSummary {
  const counts = emptyReactionCounts();
  let mine: ReactionType | null = null;
  for (const row of rows) {
    counts[row.type] += 1;
    if (row.userId === viewerId) mine = row.type;
  }
  return { counts, mine };
}
