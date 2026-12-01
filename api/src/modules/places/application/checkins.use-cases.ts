import { Injectable } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import {
  ConflictError,
  NotFoundError,
  ValidationError,
} from "../../../shared/domain-error.js";
import { TransactionRunner } from "../../../shared/transaction-runner.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import { NotificationPort } from "../../notifications/application/notification.port.js";
import {
  type SubmittedFix,
  verifyCheckin,
} from "../domain/checkin-verification.js";
import {
  decodeTimelineCursor,
  encodeTimelineCursor,
} from "../domain/timeline-cursor.js";
import {
  CheckinRepository,
  CheckinType,
  CheckinWithPlace,
} from "./checkin.repository.js";
import { SavedPlaceRepository } from "./saved-place.repository.js";
import { RequestIdReusedError } from "./saved-places.use-cases.js";

export const DEFAULT_TIMELINE_PAGE_SIZE = 30;

export class AlreadyCheckedInError extends ConflictError {
  readonly code = "ALREADY_CHECKED_IN";

  constructor() {
    super("You are already checked in at this place");
  }
}

export class NotCheckedInError extends ConflictError {
  readonly code = "NOT_CHECKED_IN";

  constructor() {
    super("You are not checked in at this place");
  }
}

export type CheckInCommand = {
  callerId: string;
  familyId: string;
  placeId: string;
  requestId: string;
  type: CheckinType;
  /** The phone's current fix, only if the user allowed location. */
  fix?: SubmittedFix;
};

export type StoredCheckin = { checkin: CheckinWithPlace; created: boolean };

export type TimelinePage = {
  items: CheckinWithPlace[];
  nextCursor: string | null;
};

/**
 * Manual check-in and check-out (F09). Source is always MANUAL and the server
 * alone decides VERIFIED. Check-ins follow the visibility of their place: at a
 * PRIVATE place only the member who saved it can check in and see it.
 */
@Injectable()
export class CheckinsUseCases {
  constructor(
    private readonly checkins: CheckinRepository,
    private readonly places: SavedPlaceRepository,
    private readonly families: FamilyAccessPolicy,
    private readonly transactions: TransactionRunner,
    private readonly notifications: NotificationPort,
    private readonly clock: Clock
  ) {}

  async checkIn(command: CheckInCommand): Promise<StoredCheckin> {
    const { callerId, familyId, placeId, type } = command;
    await this.families.getFamilyForActiveMember(callerId, familyId);
    const place = await this.places.findVisible(familyId, placeId, callerId);
    if (place === null) throw new NotFoundError("Not found");

    return this.transactions.run(async (transaction) => {
      // One member's check-ins run one at a time, so the replay lookup and
      // the double check-in rule below cannot race.
      await this.checkins.lockMember(familyId, callerId, transaction);
      const replay = await this.checkins.findByRequest(
        callerId,
        command.requestId,
        transaction
      );
      if (replay !== null) {
        const same =
          replay.familyId === familyId &&
          replay.placeId === placeId &&
          replay.type === type;
        if (!same) throw new RequestIdReusedError();
        return {
          checkin: { ...replay, placeName: place.name },
          created: false,
        };
      }

      const latest = await this.checkins.findLatest(
        familyId,
        callerId,
        transaction
      );
      const inHere = latest?.type === "IN" && latest.placeId === placeId;
      if (type === "IN" && inHere) throw new AlreadyCheckedInError();
      if (type === "OUT" && !inHere) throw new NotCheckedInError();

      const checkin = await this.checkins.insert(
        {
          familyId,
          userId: callerId,
          placeId,
          requestId: command.requestId,
          type,
          verification: verifyCheckin(place, command.fix, this.clock.now()),
        },
        transaction
      );
      // Commits with the check-in; never sent on a replay. Nobody else may
      // see a PRIVATE place, so nobody else is told about it.
      // TODO(realtime): no check-in hint type exists in
      // docs/contracts/realtime-hints.md yet. NotificationService already
      // sends `notification.created` to each recipient after commit.
      if (place.visibility === "SHARED") {
        await this.notifications.notify(
          {
            type: "CHECKIN_CREATED",
            familyId,
            actorId: callerId,
            entityId: checkin.id,
            occurredAt: checkin.createdAt,
          },
          transaction
        );
      }
      return { checkin: { ...checkin, placeName: place.name }, created: true };
    });
  }

  async timeline(
    callerId: string,
    familyId: string,
    page: { cursor?: string; limit?: number }
  ): Promise<TimelinePage> {
    await this.families.getFamilyForActiveMember(callerId, familyId);
    const before =
      page.cursor === undefined ? null : decodeTimelineCursor(page.cursor);
    if (page.cursor !== undefined && before === null) {
      throw new ValidationError("Invalid cursor");
    }
    const limit = page.limit ?? DEFAULT_TIMELINE_PAGE_SIZE;
    const rows = await this.checkins.listVisible(
      familyId,
      callerId,
      before,
      limit + 1
    );
    const items = rows.slice(0, limit);
    const last = items.at(-1);
    return {
      items,
      nextCursor:
        rows.length > limit && last ? encodeTimelineCursor(last) : null,
    };
  }
}
