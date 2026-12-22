import type { TransactionContext } from "../../../shared/transaction-runner.js";
import type { CheckinType, PlaceVisibility } from "../domain/saved-place.js";

export { CHECKIN_TYPES, PLACE_VISIBILITIES } from "../domain/saved-place.js";
export type { CheckinType, PlaceVisibility } from "../domain/saved-place.js";

export type PlaceInput = {
  name: string;
  description?: string;
  lat: number;
  lon: number;
  radius: number;
  visibility: PlaceVisibility;
};
export type PlaceIdentity = Pick<
  PlaceInput,
  "name" | "lat" | "lon" | "visibility"
>;
export type SavedPlace = Omit<PlaceInput, "description"> & {
  description: string | null;
  id: string;
  familyId: string;
  createdBy: string;
  createdAt: Date;
};
export type Checkin = {
  id: string;
  familyId: string;
  userId: string;
  placeId: string | null;
  type: CheckinType;
  source: "MANUAL";
  verification: "VERIFIED" | "UNVERIFIED";
  createdAt: Date;
};
export type CheckinInput = {
  requestId: string;
  placeId: string;
  type: CheckinType;
  lat?: number;
  lon?: number;
  accuracy?: number;
};
export type PlaceScope = { familyId: string; userId: string };

export abstract class SavedPlacesRepository {
  abstract list(
    tx: TransactionContext,
    scope: PlaceScope
  ): Promise<SavedPlace[]>;
  abstract find(
    tx: TransactionContext,
    scope: PlaceScope,
    id: string
  ): Promise<SavedPlace | null>;
  abstract hasDuplicate(
    tx: TransactionContext,
    scope: PlaceScope,
    place: PlaceIdentity,
    exceptId?: string
  ): Promise<boolean>;
  abstract create(
    tx: TransactionContext,
    scope: PlaceScope,
    input: PlaceInput
  ): Promise<SavedPlace>;
  abstract update(
    tx: TransactionContext,
    id: string,
    input: Partial<PlaceInput>
  ): Promise<SavedPlace>;
  abstract remove(tx: TransactionContext, id: string): Promise<void>;
  abstract findCheckin(
    tx: TransactionContext,
    scope: PlaceScope,
    requestId: string
  ): Promise<{ event: Checkin; originalPlaceId: string } | null>;
  abstract createCheckin(
    tx: TransactionContext,
    scope: PlaceScope,
    input: CheckinInput,
    verification: Checkin["verification"],
    isPrivate: boolean
  ): Promise<Checkin>;
  abstract timeline(
    tx: TransactionContext,
    scope: PlaceScope,
    cursor: string | undefined,
    take: number
  ): Promise<Checkin[] | null>;
}
