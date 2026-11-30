import { Injectable } from "@nestjs/common";
import {
  ConflictError,
  ForbiddenError,
  NotFoundError,
} from "../../../shared/domain-error.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import { placeNameKey } from "../domain/place-name.js";
import {
  SavedPlaceChanges,
  SavedPlaceRecord,
  SavedPlaceRepository,
  SavedPlaceVisibility,
  StoredPlace,
} from "./saved-place.repository.js";

export class PlaceNameTakenError extends ConflictError {
  readonly code = "PLACE_NAME_TAKEN";

  constructor() {
    super("You already have a place with this name in this family");
  }
}

export class RequestIdReusedError extends ConflictError {
  readonly code = "REQUEST_ID_REUSED";

  constructor() {
    super("requestId was already used for another family");
  }
}

export type CreateSavedPlaceCommand = {
  callerId: string;
  familyId: string;
  requestId: string;
  name: string;
  lat: number;
  lon: number;
  visibility: SavedPlaceVisibility;
};

export type PlaceCommand = {
  callerId: string;
  familyId: string;
  placeId: string;
};

type PlaceFields = Partial<
  Pick<SavedPlaceRecord, "name" | "lat" | "lon" | "visibility">
>;

/**
 * Saved places (F08). Every call first checks active membership, so a former
 * member and an outsider both get 404. A PRIVATE place is visible to its
 * creator only; only the creator may change or delete a place.
 */
@Injectable()
export class SavedPlacesUseCases {
  constructor(
    private readonly places: SavedPlaceRepository,
    private readonly families: FamilyAccessPolicy
  ) {}

  async create(command: CreateSavedPlaceCommand): Promise<StoredPlace> {
    const { callerId, ...fields } = command;
    await this.families.getFamilyForActiveMember(callerId, command.familyId);
    const stored = await this.places.createOnce({
      ...fields,
      createdBy: callerId,
      nameKey: placeNameKey(command.name),
    });
    if (stored === null) throw new PlaceNameTakenError();
    if (stored.place.familyId !== command.familyId) {
      throw new RequestIdReusedError();
    }
    return stored;
  }

  async list(callerId: string, familyId: string): Promise<SavedPlaceRecord[]> {
    await this.families.getFamilyForActiveMember(callerId, familyId);
    return this.places.listVisible(familyId, callerId);
  }

  async update(
    command: PlaceCommand & { changes: PlaceFields }
  ): Promise<SavedPlaceRecord> {
    const place = await this.requireOwnPlace(command);
    // A JSON null skips the optional-field validators, so treat it as "unchanged".
    const changes: SavedPlaceChanges = Object.fromEntries(
      Object.entries(command.changes).filter(([, value]) => value != null)
    );
    if (changes.name !== undefined)
      changes.nameKey = placeNameKey(changes.name);
    const updated = await this.places.update(place.id, changes);
    if (updated === null) throw new PlaceNameTakenError();
    return updated;
  }

  async delete(command: PlaceCommand): Promise<void> {
    const place = await this.requireOwnPlace(command);
    await this.places.delete(place.id);
  }

  private async requireOwnPlace({ callerId, familyId, placeId }: PlaceCommand) {
    await this.families.getFamilyForActiveMember(callerId, familyId);
    const place = await this.places.findVisible(familyId, placeId, callerId);
    // Someone else's PRIVATE place is not visible, so it is a 404 like a guess.
    if (place === null) throw new NotFoundError("Not found");
    if (place.createdBy !== callerId) {
      throw new ForbiddenError(
        "Only the member who saved a place can change it"
      );
    }
    return place;
  }
}
