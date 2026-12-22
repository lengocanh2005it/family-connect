import { Injectable, Logger } from "@nestjs/common";
import { ConflictError, NotFoundError } from "../../../shared/domain-error.js";
import {
  TransactionRunner,
  type TransactionContext,
} from "../../../shared/transaction-runner.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import { NotificationPort } from "../../notifications/application/notification.port.js";
import { HintPublisher } from "../../realtime/application/hint-publisher.js";
import { canViewPlace, verifyCheckin } from "../domain/saved-place.js";
import {
  SavedPlacesRepository,
  type CheckinInput,
  type PlaceIdentity,
  type PlaceInput,
  type PlaceScope,
} from "./saved-places.repository.js";

class RequestIdConflictError extends ConflictError {
  override readonly code = "REQUEST_ID_CONFLICT";
}

@Injectable()
export class SavedPlacesService {
  private readonly logger = new Logger(SavedPlacesService.name);

  constructor(
    private readonly repository: SavedPlacesRepository,
    private readonly familyAccess: FamilyAccessPolicy,
    private readonly transactions: TransactionRunner,
    private readonly notifications: NotificationPort,
    private readonly hints: HintPublisher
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

  async checkin(scope: PlaceScope, input: CheckinInput) {
    const { event, created, notified } = await this.inFamily(
      scope,
      async (tx) => {
        const existing = await this.repository.findCheckin(
          tx,
          scope,
          input.requestId
        );
        if (existing) {
          if (
            existing.originalPlaceId !== input.placeId.toLowerCase() ||
            existing.event.type !== input.type
          ) {
            throw new RequestIdConflictError(
              "requestId already used for a different check-in"
            );
          }
          return { event: existing.event, created: false, notified: [] };
        }

        const place = await this.requirePlace(tx, scope, input.placeId);
        const isPrivate = place.visibility === "PRIVATE";
        const event = await this.repository.createCheckin(
          tx,
          scope,
          input,
          verifyCheckin(input, place),
          isPrivate
        );
        const inboxRows = isPrivate
          ? []
          : await this.notifications.notify(
              {
                type: "CHECKIN_CREATED",
                familyId: scope.familyId,
                actorId: scope.userId,
                entityId: event.id,
                occurredAt: event.createdAt,
              },
              tx
            );
        return { event, created: true, notified: inboxRows };
      }
    );
    // After commit: a rolled-back check-in must not leave a hint behind.
    // Best effort, like every hint: a realtime failure never fails the check-in.
    try {
      await Promise.all(
        notified.map(({ recipientId, notificationId }) =>
          this.hints.publishToProfiles([recipientId], {
            type: "notification.created",
            notificationId,
            occurredAt: event.createdAt,
          })
        )
      );
    } catch (error) {
      this.logger.error(`Check-in ${event.id}: hint failed`, error);
    }
    return { event, created };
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
