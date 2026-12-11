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
  /** Last accepted monotonic seq for this share (0 = nothing received yet). */
  readonly lastSeq: number;
}

export interface SampleRecord {
  readonly id: string;
  readonly shareId: string;
  readonly clientSampleId: string;
  readonly seq: number;
  readonly lat: number;
  readonly lon: number;
  readonly accuracyM: number;
  readonly capturedAt: Date;
  readonly receivedAt: Date;
  readonly batteryPct: number | null;
}

export interface MemberQuickStatus {
  readonly statusText: string | null;
  readonly statusEmoji: string | null;
  readonly statusExpiresAt: Date | null;
}

export interface ShareWithSample {
  readonly share: ShareRecord;
  /** Most recent accepted sample, or null if none received yet. */
  readonly latestSample: SampleRecord | null;
  /** Share owner's quick status (raw, unfiltered by expiry), or null fields when unset. */
  readonly quickStatus: MemberQuickStatus | null;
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
   * Lock and find a share by its primary key inside an active transaction.
   * Returns null when no record exists.
   */
  abstract findByIdForUpdate(
    id: string,
    tx: TransactionContext
  ): Promise<ShareRecord | null>;

  /**
   * Persist a new share together with its recipient rows in one atomic unit.
   * The caller is responsible for supplying a transaction context when
   * idempotency requires atomicity.
   *
   * Throws Error("COMMAND_ID_CONFLICT") when the commandId already exists.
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
   * Atomically update visibilityMode and synchronize location_share_recipients.
   * When visibilityMode is "RECIPIENTS" and recipients is omitted, the existing
   * recipient rows are preserved untouched.
   */
  abstract updateRecipients(
    data: {
      shareId: string;
      visibilityMode: "FAMILY" | "RECIPIENTS";
      recipients?: string[]; // empty when FAMILY; omitted preserves current recipients
    },
    tx?: TransactionContext
  ): Promise<ShareRecord>;

  // ── Location sample methods (W1-T7) ──────────────────────────────────────

  /**
   * Conditionally insert a new location sample.
   *
   * Rules (all must hold atomically):
   *   - Reject a share that stopped or expired before the write.
   *   - If (shareId, clientSampleId) already exists → return the existing
   *     SampleRecord (idempotent dedup). The share's lastSeq is NOT touched.
   *   - If seq <= share.lastSeq → stale write; skip; return null.
   *   - Otherwise → insert the sample and update share.last_seq to seq;
   *     return the new SampleRecord.
   *
   * Never overwrites a newer sample with an older seq.
   */
  abstract upsertSample(data: {
    id: string;
    shareId: string;
    clientSampleId: string;
    seq: number;
    lat: number;
    lon: number;
    accuracyM: number;
    capturedAt: Date;
    receivedAt: Date;
    batteryPct?: number;
  }): Promise<SampleRecord | null>;

  /**
   * Return shares + latest sample visible to the caller inside a family.
   *
   * Filtering rules (enforced server-side, never on the client):
   *   - share.family_id === familyId
   *   - Caller owns the share, the audience is FAMILY,
   *     or callerId is a selected recipient.
   *
   * Returns active shares and the latest visible ended share for each owner
   * without an active visible share. Ended shares have no sample payload.
   */
  abstract listFamilySharesForRecipient(
    familyId: string,
    callerId: string,
    now: Date
  ): Promise<ShareWithSample[]>;

  /** Stops every ACTIVE share owned by the Profile in the Family (membership revocation, #30). */
  abstract revokeActiveSharesForMember(
    tx: TransactionContext,
    familyId: string,
    ownerUserId: string,
    revokedAt: Date
  ): Promise<void>;

  /** Removes the Profile from every selected-recipient list in the Family (#30). */
  abstract removeMemberFromRecipients(
    tx: TransactionContext,
    familyId: string,
    recipientUserId: string
  ): Promise<void>;

  /** Materializes due ACTIVE shares as EXPIRED. Returns the affected count. */
  abstract expireDueShares(now: Date, limit: number): Promise<number>;

  /** Deletes samples received strictly before `receivedBefore`. Returns the affected count. */
  abstract deleteSamplesReceivedBefore(
    receivedBefore: Date,
    limit: number
  ): Promise<number>;
}
