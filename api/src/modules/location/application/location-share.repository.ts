/**
 * LocationShareRepository – application port (abstract class so NestJS DI can
 * bind a concrete implementation by token).
 *
 * Layer: application  (depends only on domain + shared)
 *
 * All methods that touch multiple tables are handed a TransactionContext so the
 * use-case can wrap them in a single Prisma transaction.
 */

import type { TransactionContext } from "../../../shared/transaction-runner.js";

// ── Value objects returned by repository reads ────────────────────────────

export interface ShareRecord {
  readonly id: string;
  readonly familyId: string;
  readonly ownerUserId: string;
  /** "ACTIVE" | "STOPPED" | "EXPIRED" */
  readonly state: string;
  /** "FAMILY" | "RECIPIENTS" */
  readonly visibilityMode: string;
  readonly commandId: string;
  readonly startedAt: Date;
  readonly expiresAt: Date;
  readonly revokedAt: Date | null;
  /** Populated only when visibilityMode === "RECIPIENTS" */
  readonly recipients: string[];
}

export interface FamilyMemberRecord {
  readonly userId: string;
}

// ── Port ──────────────────────────────────────────────────────────────────

export abstract class LocationShareRepository {
  /**
   * Find an existing share by its idempotency key.
   * Returns null when no record matches.
   */
  abstract findByCommandId(commandId: string): Promise<ShareRecord | null>;

  /**
   * Find a share by its primary key.
   * Returns null when no record exists.
   */
  abstract findById(id: string): Promise<ShareRecord | null>;

  /**
   * Persist a new share together with its recipient rows in one atomic unit.
   * The caller is responsible for supplying a transaction context when
   * idempotency requires atomicity.
   *
   * Throws ConflictError when the commandId already exists (race condition).
   */
  abstract create(
    data: {
      id: string;
      familyId: string;
      ownerUserId: string;
      commandId: string;
      expiresAt: Date;
      startedAt: Date;
      visibilityMode: "FAMILY" | "RECIPIENTS";
      recipients: string[]; // empty when FAMILY
    },
    tx?: TransactionContext
  ): Promise<ShareRecord>;

  /**
   * Revoke (stop) an active share.  Idempotent: if the share is already
   * stopped/expired, the implementation does nothing and returns the current
   * record.
   */
  abstract stop(
    shareId: string,
    revokedAt: Date,
    tx?: TransactionContext
  ): Promise<ShareRecord>;

  /**
   * List all active family members for the given family.
   * Used to validate that every explicit recipient belongs to the family.
   */
  abstract listActiveFamilyMembers(
    familyId: string
  ): Promise<FamilyMemberRecord[]>;
}
