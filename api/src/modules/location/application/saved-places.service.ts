import { Injectable } from "@nestjs/common";
import { ConflictError, NotFoundError } from "../../../shared/domain-error.js";
import {
  TransactionRunner,
  type TransactionContext,
} from "../../../shared/transaction-runner.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import { NotificationPort } from "../../notifications/application/notification.port.js";
import { canViewPlace, verifyCheckin } from "../domain/saved-place.js";
import {
  SavedPlacesRepository,
  type CheckinInput,
  type PlaceIdentity,
  type PlaceInput,
  type PlaceScope,
} from "./saved-places.repository.js";

@Injectable()
export class SavedPlacesService {
  constructor(
    private readonly repository: SavedPlacesRepository,
    private readonly familyAccess: FamilyAccessPolicy,
    private readonly transactions: TransactionRunner,
    private readonly notifications: NotificationPort
  ) {}

  list(scope: PlaceScope) {
    return this.inFamily(scope, (tx) => this.repository.list(tx, scope));
  }

  get(scope: PlaceScope, id: string) {
    return this.inFamily(scope, (tx) => this.requirePlace(tx, scope, id));
  }

  create(scope: PlaceScope, input: PlaceInput) {
    return this.inFamily(scope, async (tx) => {
      await this.requireUnique(tx, scope, input);
      return this.repository.create(tx, scope, input);
    });
  }

  update(scope: PlaceScope, id: string, input: Partial<PlaceInput>) {
    return this.inFamily(scope, async (tx) => {
      const place = await this.requirePlace(tx, scope, id, true);
      await this.requireUnique(
        tx,
        scope,
        {
          name: input.name ?? place.name,
          lat: input.lat ?? place.lat,
          lon: input.lon ?? place.lon,
          visibility: input.visibility ?? place.visibility,
        },
        id
      );
      return this.repository.update(tx, id, input);
    });
  }

  remove(scope: PlaceScope, id: string) {
    return this.inFamily(scope, async (tx) => {
      await this.requirePlace(tx, scope, id, true);
      await this.repository.remove(tx, id);
    });
  }

  checkin(scope: PlaceScope, input: CheckinInput) {
    return this.inFamily(scope, async (tx) => {
      const existing = await this.repository.findCheckin(
        tx,
        scope,
        input.requestId
      );
      if (existing) return { event: existing, created: false };

      const place = await this.requirePlace(tx, scope, input.placeId);
      const isPrivate = place.visibility === "PRIVATE";
      const event = await this.repository.createCheckin(
        tx,
        scope,
        input,
        verifyCheckin(input, place),
        isPrivate
      );
      if (!isPrivate) {
        await this.notifications.notify(
          {
            type: "CHECKIN_CREATED",
            familyId: scope.familyId,
            actorId: scope.userId,
            entityId: event.id,
            occurredAt: event.createdAt,
          },
          tx
        );
      }
      return { event, created: true };
    });
  }

  timeline(scope: PlaceScope, cursor?: string, limit = 20) {
    return this.inFamily(scope, async (tx) => {
      const rows = await this.repository.timeline(tx, scope, cursor, limit + 1);
      if (!rows) throw new NotFoundError("Not found");
      const items = rows.slice(0, limit);
      return {
        items,
        nextCursor: rows.length > limit ? items[limit - 1].id : null,
      };
    });
  }

  private inFamily<T>(
    scope: PlaceScope,
    work: (tx: TransactionContext) => Promise<T>
  ) {
    return this.transactions.run(
      async (tx) => {
        // Serialize against membership changes, place edits and concurrent retries.
        await this.familyAccess.requireActiveMembersInTransaction(
          tx,
          scope.familyId,
          [scope.userId]
        );
        return work(tx);
      },
      { isolationLevel: "ReadCommitted" }
    );
  }

  private async requirePlace(
    tx: TransactionContext,
    scope: PlaceScope,
    id: string,
    edit = false
  ) {
    const place = await this.repository.find(tx, scope, id);
    if (
      !place ||
      !canViewPlace(place, scope.userId) ||
      (edit && place.createdBy !== scope.userId)
    ) {
      throw new NotFoundError("Not found");
    }
    return place;
  }

  private async requireUnique(
    tx: TransactionContext,
    scope: PlaceScope,
    input: PlaceIdentity,
    exceptId?: string
  ) {
    if (await this.repository.hasDuplicate(tx, scope, input, exceptId)) {
      throw new ConflictError("Saved place already exists");
    }
  }
}
