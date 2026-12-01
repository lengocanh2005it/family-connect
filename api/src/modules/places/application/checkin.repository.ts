import type { TransactionContext } from "../../../shared/transaction-runner.js";
import type { CheckinVerification } from "../domain/checkin-verification.js";

export const CHECKIN_TYPES = ["IN", "OUT"] as const;
export type CheckinType = (typeof CHECKIN_TYPES)[number];

export type CheckinRecord = {
  id: string;
  familyId: string;
  userId: string;
  placeId: string;
  requestId: string;
  type: CheckinType;
  /** Always MANUAL: a check-in is never presented as an OS geofence event. */
  source: "MANUAL";
  verification: CheckinVerification;
  createdAt: Date;
};

export type NewCheckin = Omit<CheckinRecord, "id" | "source" | "createdAt">;

export type CheckinWithPlace = CheckinRecord & { placeName: string };

/** A point in the timeline ordered by (createdAt, id), both descending. */
export type TimelinePosition = { createdAt: Date; id: string };

export abstract class CheckinRepository {
  /** Serializes check-ins of one member in one family until the transaction ends. */
  abstract lockMember(
    familyId: string,
    userId: string,
    transaction: TransactionContext
  ): Promise<void>;

  abstract findByRequest(
    userId: string,
    requestId: string,
    transaction: TransactionContext
  ): Promise<CheckinRecord | null>;

  /** The member's newest check-in or check-out in the family, at any place. */
  abstract findLatest(
    familyId: string,
    userId: string,
    transaction: TransactionContext
  ): Promise<CheckinRecord | null>;

  abstract insert(
    checkin: NewCheckin,
    transaction: TransactionContext
  ): Promise<CheckinRecord>;

  /**
   * Check-ins strictly older than `before`, newest first, at places the viewer
   * may see: SHARED places, and the viewer's own PRIVATE ones.
   */
  abstract listVisible(
    familyId: string,
    viewerId: string,
    before: TimelinePosition | null,
    limit: number
  ): Promise<CheckinWithPlace[]>;

  /** Ids of every check-in at the place, so their notifications can be removed. */
  abstract idsAtPlace(
    placeId: string,
    transaction: TransactionContext
  ): Promise<string[]>;
}
