import type { ReactionType } from "../domain/reaction.js";

/** The caller's one reaction per moment (F14). */
export abstract class ReactionRepository {
  /**
   * Adds the reaction, or changes its type when the user already reacted.
   * Concurrent calls leave exactly one row.
   */
  abstract set(
    momentId: string,
    userId: string,
    type: ReactionType,
    at: Date
  ): Promise<void>;

  /** Removes the user's reaction; a no-op when there is none. */
  abstract remove(momentId: string, userId: string): Promise<void>;
}
