import type { TransactionContext } from "../../../shared/transaction-runner.js";

export const SAVED_PLACE_VISIBILITIES = ["PRIVATE", "SHARED"] as const;
export type SavedPlaceVisibility = (typeof SAVED_PLACE_VISIBILITIES)[number];

export type SavedPlaceRecord = {
  id: string;
  familyId: string;
  createdBy: string;
  name: string;
  lat: number;
  lon: number;
  visibility: SavedPlaceVisibility;
  createdAt: Date;
  updatedAt: Date;
};

export type NewSavedPlace = Pick<
  SavedPlaceRecord,
  "familyId" | "createdBy" | "name" | "lat" | "lon" | "visibility"
> & { requestId: string; nameKey: string };

export type SavedPlaceChanges = Partial<
  Pick<SavedPlaceRecord, "name" | "lat" | "lon" | "visibility">
> & { nameKey?: string };

/** `created` is false when an earlier request with the same requestId stored it. */
export type StoredPlace = { place: SavedPlaceRecord; created: boolean };

export abstract class SavedPlaceRepository {
  /**
   * Stores the place once per (createdBy, requestId) and returns the stored
   * row either way. Returns null when the creator already has a place with
   * this name key in the family.
   */
  abstract createOnce(place: NewSavedPlace): Promise<StoredPlace | null>;

  /** SHARED places of the family plus the viewer's own PRIVATE ones, newest first. */
  abstract listVisible(
    familyId: string,
    viewerId: string
  ): Promise<SavedPlaceRecord[]>;

  /** The place if it is in the family and the viewer may see it, else null. */
  abstract findVisible(
    familyId: string,
    placeId: string,
    viewerId: string
  ): Promise<SavedPlaceRecord | null>;

  /** Returns null when the new name key is already taken by the creator. */
  abstract update(
    placeId: string,
    changes: SavedPlaceChanges,
    transaction?: TransactionContext
  ): Promise<SavedPlaceRecord | null>;

  abstract delete(
    placeId: string,
    transaction?: TransactionContext
  ): Promise<void>;
}
