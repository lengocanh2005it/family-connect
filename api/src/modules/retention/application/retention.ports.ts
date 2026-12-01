import { SYNC_CURSOR_MAX_AGE_MS } from "../../../shared/sync-cursor.js";

const HOUR = 60 * 60 * 1000;
const DAY = 24 * HOUR;

/**
 * What the retention job deletes, and how old a row must be first
 * (docs/srs/07-database-design.md 7.5, issue #51). Ages count back from the
 * job's Clock.
 */
export const RETENTION_RULES = {
  /** GPS samples: received more than 24 hours ago. */
  "location-samples": 24 * HOUR,
  /** Shares stopped or expired more than 24 hours ago, with their recipients. */
  "location-shares": 24 * HOUR,
  /** Invites expired, used or revoked more than 7 days ago. */
  "family-invites": 7 * DAY,
  /** Auth Sessions ended or expired more than 7 days ago, with their refresh tokens. */
  "auth-sessions": 7 * DAY,
  /**
   * Soft-deleted notifications whose last change is older than the sync
   * cursor max age plus a day: no cursor the server accepts can still be
   * waiting for their tombstone (docs/contracts/sync.md, "Cursor age").
   */
  "notification-tombstones": SYNC_CURSOR_MAX_AGE_MS + DAY,
} as const;

export type RetentionRule = keyof typeof RETENTION_RULES;

/** Deletes rows older than a cutoff, a bounded batch at a time. */
export abstract class RetentionStore {
  /** Rows the rule would delete now (dry run). */
  abstract count(rule: RetentionRule, cutoff: Date): Promise<number>;
  /** Deletes at most `limit` rows and returns how many it deleted. */
  abstract deleteBatch(
    rule: RetentionRule,
    cutoff: Date,
    limit: number
  ): Promise<number>;
}
