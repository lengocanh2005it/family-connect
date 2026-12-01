import {
  SyncCursorInvalidError,
  SyncCursors,
  SyncPosition,
} from "../../../shared/sync-cursor.js";
import type {
  NotificationChange,
  NotificationChangesRepository,
} from "./notification-changes.repository.js";
import { SyncNotificationsUseCase } from "./sync-notifications.use-case.js";

const ALICE = "a0000000-0000-4000-8000-000000000001";
const BOB = "b0000000-0000-4000-8000-000000000001";
const NOW = new Date("2026-12-09T10:00:00.000Z");
const at = (iso: string, id: string): NotificationChange => ({
  id,
  familyId: "f0000000-0000-4000-8000-000000000001",
  eventType: "MEMBER_JOINED",
  entityType: "PROFILE",
  entityId: BOB,
  parentId: null,
  actorId: BOB,
  actorDisplayName: "Bob",
  count: 1,
  latestAt: new Date(iso),
  readAt: null,
  createdAt: new Date(iso),
  updatedAt: new Date(iso),
  deletedAt: null,
});

function setup() {
  const calls: { recipientId: string; after: SyncPosition | null }[] = [];
  const rows = [
    at("2026-12-09T09:00:00.000Z", "10000000-0000-4000-8000-000000000001"),
    at("2026-12-09T09:00:00.000Z", "10000000-0000-4000-8000-000000000002"),
  ];
  const repository: NotificationChangesRepository = {
    async listChanges(recipientId, after, limit) {
      calls.push({ recipientId, after });
      return rows.slice(0, limit);
    },
  };
  const cursors = new SyncCursors("secret", { now: async () => NOW });
  return { calls, sync: new SyncNotificationsUseCase(repository, cursors) };
}

it("reads only the caller's stream and resumes after the last row sent", async () => {
  const { sync, calls } = setup();

  const first = await sync.execute(ALICE, { limit: 1 });
  await sync.execute(ALICE, { since: first.nextCursor });

  expect(first.hasMore).toBe(true);
  expect(calls).toEqual([
    { recipientId: ALICE, after: null },
    {
      recipientId: ALICE,
      after: {
        updatedAt: new Date("2026-12-09T09:00:00.000Z"),
        id: "10000000-0000-4000-8000-000000000001",
      },
    },
  ]);
});

it("rejects another user's cursor before reading anything", async () => {
  const { sync, calls } = setup();
  const bobs = await sync.execute(BOB, {});
  calls.length = 0;

  await expect(
    sync.execute(ALICE, { since: bobs.nextCursor })
  ).rejects.toBeInstanceOf(SyncCursorInvalidError);
  expect(calls).toEqual([]);
});
