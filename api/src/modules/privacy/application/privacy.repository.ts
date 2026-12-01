/**
 * PrivacyRepository – application port for F22 (W3-N1).
 *
 * Layer: application (depends only on shared).
 */

export interface PrivacyViewer {
  readonly userId: string;
  readonly displayName: string;
}

export interface MyActiveShare {
  readonly shareId: string;
  readonly familyId: string;
  readonly familyName: string;
  readonly visibilityMode: "FAMILY" | "RECIPIENTS";
  readonly startedAt: Date;
  readonly expiresAt: Date;
  /**
   * Who can read this share's location right now: every other ACTIVE member
   * for FAMILY, or the recipients who are still ACTIVE members for RECIPIENTS.
   */
  readonly viewers: PrivacyViewer[];
}

export interface DeletionRequestRecord {
  readonly id: string;
  readonly status: "PENDING" | "DONE";
  readonly createdAt: Date;
}

export abstract class PrivacyRepository {
  /**
   * The caller's own shares that are ACTIVE and not expired at [now], in
   * families where the caller is still an ACTIVE member. Never other users' shares.
   */
  abstract listMyActiveShares(
    profileId: string,
    now: Date
  ): Promise<MyActiveShare[]>;

  /**
   * Stores a PENDING request, or returns the one already PENDING for this
   * profile (`created: false`). Never deletes anything.
   */
  abstract createDeletionRequest(data: {
    id: string;
    profileId: string;
    reason: string | null;
    createdAt: Date;
  }): Promise<{ request: DeletionRequestRecord; created: boolean }>;
}
