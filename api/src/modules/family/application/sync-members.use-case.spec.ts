import { NotFoundError } from "../../../shared/domain-error.js";
import { SyncCursors, SyncPosition } from "../../../shared/sync-cursor.js";
import { FamilyAccessPolicy } from "./family-access.policy.js";
import type {
  MemberChange,
  MemberChangesRepository,
} from "./member-changes.repository.js";
import { SyncFamilyMembersUseCase } from "./sync-members.use-case.js";

const FAMILY = "f0000000-0000-4000-8000-000000000001";
const ALICE = "a0000000-0000-4000-8000-000000000001";
const NOW = new Date("2026-12-09T10:00:00.000Z");

function setup() {
  const active = new Set([ALICE]);
  const calls: { after: SyncPosition | null; limit: number }[] = [];
  const rows: MemberChange[] = [
    {
      id: ALICE,
      updatedAt: new Date("2026-12-09T09:00:00.000Z"),
      displayName: "Alice",
      role: "OWNER",
      deletedAt: null,
    },
  ];
  const repository: MemberChangesRepository = {
    async listMemberChanges(_familyId, after, limit) {
      calls.push({ after, limit });
      return rows;
    },
  };
  const access = new FamilyAccessPolicy({
    async findForActiveMember(familyId, profileId) {
      return familyId === FAMILY && active.has(profileId)
        ? { id: FAMILY, name: "Family" }
        : null;
    },
  });
  const cursors = new SyncCursors("secret", { now: async () => NOW });
  return {
    active,
    calls,
    sync: new SyncFamilyMembersUseCase(repository, access, cursors),
  };
}

it("returns a snapshot with a cursor the next call resumes from", async () => {
  const { sync, calls } = setup();

  const first = await sync.execute(ALICE, FAMILY, {});
  await sync.execute(ALICE, FAMILY, { since: first.nextCursor, limit: 5 });

  expect(first.items.map((m) => m.id)).toEqual([ALICE]);
  expect(calls).toEqual([
    { after: null, limit: 101 },
    {
      after: { updatedAt: new Date("2026-12-09T09:00:00.000Z"), id: ALICE },
      limit: 6,
    },
  ]);
});

it("hides the family from a non-member before reading the cursor", async () => {
  const { sync, active, calls } = setup();
  active.clear();

  await expect(
    sync.execute(ALICE, FAMILY, { since: "not-a-cursor" })
  ).rejects.toBeInstanceOf(NotFoundError);
  expect(calls).toEqual([]);
});

it("rejects a cursor from another family's stream", async () => {
  const { sync } = setup();
  const other = await new SyncCursors("secret", { now: async () => NOW }).page(
    "members:another-family",
    null,
    [],
    10
  );

  await expect(
    sync.execute(ALICE, FAMILY, { since: other.nextCursor })
  ).rejects.toMatchObject({ code: "SYNC_CURSOR_INVALID" });
});
