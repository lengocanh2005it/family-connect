import type {
  TransactionContext,
  TransactionRunner,
} from "../../../shared/transaction-runner.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import { FamilyRepository } from "../../family/application/family.repository.js";
import type {
  NotificationPort,
  NotifyCommand,
} from "../../notifications/application/notification.port.js";
import {
  CheckinRecord,
  CheckinRepository,
  NewCheckin,
  CheckinWithPlace,
  TimelinePosition,
} from "./checkin.repository.js";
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

/** Transactions and a NotificationPort that keep notifications only on commit. */
export function fakeTransactionalNotifications() {
  const notified: NotifyCommand[] = [];
  const deleted: string[] = [];
  let pending: NotifyCommand[] = [];
  const transactions: TransactionRunner = {
    async run(work) {
      pending = [];
      const result = await work({} as TransactionContext);
      notified.push(...pending);
      return result;
    },
    afterCommit: (_transaction, callback) => callback(),
  };
  const notifications: NotificationPort = {
    notify(command) {
      pending.push(command);
      return Promise.resolve();
    },
    conversationOpened: () => Promise.resolve(),
    entityDeleted(entityId, _transaction, options) {
      deleted.push(
        options?.exceptRecipientId === undefined
          ? entityId
          : `${entityId} except ${options.exceptRecipientId}`
      );
      return Promise.resolve();
    },
  };
  return { transactions, notifications, notified, deleted };
}

// In-memory twin of PrismaCheckinRepository; visibility follows the place.
export class InMemoryCheckinRepository extends CheckinRepository {
  readonly rows: CheckinRecord[] = [];
  private nextId = 1;

  constructor(private readonly places: InMemorySavedPlaceRepository) {
    super();
  }

  lockMember() {
    return Promise.resolve();
  }

  findByRequest(userId: string, requestId: string) {
    const row = this.rows.find(
      (r) => r.userId === userId && r.requestId === requestId
    );
    return Promise.resolve(row ?? null);
  }

  findLatest(familyId: string, userId: string) {
    const mine = this.rows.filter(
      (r) => r.familyId === familyId && r.userId === userId
    );
    return Promise.resolve(mine.at(-1) ?? null);
  }

  insert(checkin: NewCheckin) {
    const row: CheckinRecord = {
      ...checkin,
      id: crypto.randomUUID(), // the timeline cursor only accepts UUIDs
      source: "MANUAL",
      // Strictly increasing, so newest-first order is deterministic.
      createdAt: new Date(Date.UTC(2026, 11, 9) + this.nextId++),
    };
    this.rows.push(row);
    return Promise.resolve(row);
  }

  async listVisible(
    familyId: string,
    viewerId: string,
    before: TimelinePosition | null,
    limit: number
  ): Promise<CheckinWithPlace[]> {
    const entries: CheckinWithPlace[] = [];
    for (const row of [...this.rows].reverse()) {
      if (before && row.createdAt >= before.createdAt) continue;
      const place = await this.places.findVisible(
        familyId,
        row.placeId,
        viewerId
      );
      if (place) entries.push({ ...row, placeName: place.name });
    }
    return entries.slice(0, limit);
  }

  idsAtPlace(placeId: string) {
    return Promise.resolve(
      this.rows.filter((r) => r.placeId === placeId).map(({ id }) => id)
    );
  }
}
