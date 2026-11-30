import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import { FamilyRepository } from "../../family/application/family.repository.js";
import {
  NewSavedPlace,
  SavedPlaceChanges,
  SavedPlaceRecord,
  SavedPlaceRepository,
  StoredPlace,
} from "./saved-place.repository.js";

/** A policy over `members`: familyId -> active member ids. */
export function fakeFamilyAccess(members: Record<string, string[]>) {
  const families: FamilyRepository = {
    findForActiveMember: (familyId, profileId) =>
      Promise.resolve(
        members[familyId]?.includes(profileId)
          ? { id: familyId, name: "Family" }
          : null
      ),
  };
  return new FamilyAccessPolicy(families);
}

type Row = SavedPlaceRecord & { requestId: string; nameKey: string };

// In-memory twin of PrismaSavedPlaceRepository: same unique keys and visibility filter.
export class InMemorySavedPlaceRepository extends SavedPlaceRepository {
  readonly rows: Row[] = [];
  private nextId = 1;

  createOnce(place: NewSavedPlace): Promise<StoredPlace | null> {
    const replay = this.rows.find(
      (row) =>
        row.createdBy === place.createdBy && row.requestId === place.requestId
    );
    if (replay) return Promise.resolve({ place: replay, created: false });
    if (this.nameTaken(place.familyId, place.createdBy, place.nameKey)) {
      return Promise.resolve(null);
    }
    const now = new Date();
    const row: Row = {
      ...place,
      id: `place-${this.nextId++}`,
      createdAt: now,
      updatedAt: now,
    };
    this.rows.push(row);
    return Promise.resolve({ place: row, created: true });
  }

  listVisible(familyId: string, viewerId: string) {
    return Promise.resolve(
      this.rows.filter((row) => this.visible(row, familyId, viewerId)).reverse()
    );
  }

  findVisible(familyId: string, placeId: string, viewerId: string) {
    const row = this.rows.find(
      (candidate) =>
        candidate.id === placeId && this.visible(candidate, familyId, viewerId)
    );
    return Promise.resolve(row ?? null);
  }

  update(placeId: string, changes: SavedPlaceChanges) {
    const row = this.rows.find((candidate) => candidate.id === placeId)!;
    const taken = this.rows.some(
      (other) =>
        other.id !== placeId &&
        other.familyId === row.familyId &&
        other.createdBy === row.createdBy &&
        other.nameKey === changes.nameKey
    );
    if (taken) return Promise.resolve(null);
    Object.assign(row, changes, { updatedAt: new Date() });
    return Promise.resolve(row);
  }

  delete(placeId: string) {
    const index = this.rows.findIndex((row) => row.id === placeId);
    if (index >= 0) this.rows.splice(index, 1);
    return Promise.resolve();
  }

  private nameTaken(familyId: string, createdBy: string, nameKey: string) {
    return this.rows.some(
      (row) =>
        row.familyId === familyId &&
        row.createdBy === createdBy &&
        row.nameKey === nameKey
    );
  }

  private visible(row: Row, familyId: string, viewerId: string) {
    return (
      row.familyId === familyId &&
      (row.visibility === "SHARED" || row.createdBy === viewerId)
    );
  }
}
