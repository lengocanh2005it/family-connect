import {
  ForbiddenError,
  NotFoundError,
  ValidationError,
} from "../../../shared/domain-error.js";
import { FamilyAccessPolicy } from "../../family/application/family-access.policy.js";
import {
  FakeClock,
  FakeFamilyRepository,
} from "../../location/application/fakes.js";
import { MomentAttachmentAccess } from "./moment-attachment-access.js";
import {
  DeleteMomentUseCase,
  EditMomentUseCase,
} from "./moment-author.use-cases.js";
import {
  inlineTransactions,
  RecordingNotifications,
  TX,
} from "./events.fakes.js";
import { InMemoryMoments } from "./moment.fakes.js";
import { GetMomentUseCase, ListFeedUseCase } from "./moment-reads.use-cases.js";

const FAMILY = "family-1";
const OTHER_FAMILY = "family-2";
const ALICE = "alice";
const BOB = "bob";
const OUTSIDER = "mallory";
const T0 = Date.parse("2026-12-01T09:00:00Z");
const uuid = (n: number) =>
  `00000000-0000-4000-8000-${String(n).padStart(12, "0")}`;

function setup(count = 0) {
  const families = new FakeFamilyRepository();
  families.addMember(FAMILY, ALICE);
  families.addMember(FAMILY, BOB);
  families.addMember(OTHER_FAMILY, OUTSIDER);
  const policy = new FamilyAccessPolicy(families);
  const moments = new InMemoryMoments(families);
  for (let n = 1; n <= count; n++) {
    moments.rows.push({
      id: uuid(n),
      familyId: FAMILY,
      authorId: ALICE,
      requestId: `req-${n}`,
      caption: `moment ${n}`,
      place: null,
      mediaIds: [`photo-${n}`],
      momentAt: new Date(T0),
      // Two moments share each timestamp, so the id breaks the tie.
      createdAt: new Date(T0 + Math.ceil(n / 2) * 1000),
      updatedAt: new Date(T0),
      deletedAt: null,
      reactions: [],
    });
  }
  const clock = new FakeClock(new Date(T0 + 3_600_000));
  const notifications = new RecordingNotifications();
  return {
    moments,
    clock,
    notifications,
    list: new ListFeedUseCase(policy, moments),
    get: new GetMomentUseCase(policy, moments),
    edit: new EditMomentUseCase(policy, moments, clock),
    remove: new DeleteMomentUseCase(
      policy,
      moments,
      clock,
      inlineTransactions,
      notifications
    ),
    access: new MomentAttachmentAccess(moments, policy),
  };
}

describe("ListFeedUseCase", () => {
  it("pages newest first and follows the cursor without gaps or repeats", async () => {
    const { list } = setup(5);

    const first = await list.execute(BOB, FAMILY, { limit: 2 });
    const second = await list.execute(BOB, FAMILY, {
      limit: 2,
      cursor: first.nextCursor!,
    });
    const last = await list.execute(BOB, FAMILY, {
      limit: 2,
      cursor: second.nextCursor!,
    });

    const ids = [...first.items, ...second.items, ...last.items].map(
      (m) => m.id
    );
    expect(ids).toEqual([uuid(5), uuid(4), uuid(3), uuid(2), uuid(1)]);
    expect(last.nextCursor).toBeNull();
  });

  it("leaves deleted moments out", async () => {
    const { list, moments } = setup(2);
    moments.rows[1]!.deletedAt = new Date(T0);

    const page = await list.execute(BOB, FAMILY, {});

    expect(page.items.map((m) => m.id)).toEqual([uuid(1)]);
  });

  it("returns 404 to an outsider before reading the cursor", async () => {
    const { list } = setup(1);

    await expect(
      list.execute(OUTSIDER, FAMILY, { cursor: "garbage" })
    ).rejects.toBeInstanceOf(NotFoundError);
  });

  it("rejects a malformed cursor", async () => {
    const { list } = setup(1);

    await expect(
      list.execute(BOB, FAMILY, { cursor: "garbage" })
    ).rejects.toBeInstanceOf(ValidationError);
  });
});

describe("GetMomentUseCase", () => {
  it("returns a moment to a member and 404 to an outsider or once deleted", async () => {
    const { get, moments } = setup(1);

    await expect(get.execute(BOB, uuid(1))).resolves.toMatchObject({
      caption: "moment 1",
    });
    await expect(get.execute(OUTSIDER, uuid(1))).rejects.toBeInstanceOf(
      NotFoundError
    );
    moments.rows[0]!.deletedAt = new Date(T0);
    await expect(get.execute(BOB, uuid(1))).rejects.toBeInstanceOf(
      NotFoundError
    );
  });
});

describe("EditMomentUseCase", () => {
  it("lets the author change caption, place and time", async () => {
    const { edit, clock } = setup(1);

    const edited = await edit.execute(ALICE, uuid(1), {
      caption: "  new caption ",
      place: { label: "Hue" },
    });

    expect(edited).toMatchObject({
      caption: "new caption",
      place: { label: "Hue", lat: null, lon: null },
      momentAt: new Date(T0),
      updatedAt: clock.now(),
    });
    const cleared = await edit.execute(ALICE, uuid(1), { place: null });
    expect(cleared.place).toBeNull();
  });

  it("forbids another member and hides the moment from an outsider", async () => {
    const { edit } = setup(1);

    await expect(
      edit.execute(BOB, uuid(1), { caption: "mine now" })
    ).rejects.toBeInstanceOf(ForbiddenError);
    await expect(
      edit.execute(OUTSIDER, uuid(1), { caption: "mine now" })
    ).rejects.toBeInstanceOf(NotFoundError);
  });

  it("rejects half a point or a future time", async () => {
    const { edit, clock } = setup(1);

    await expect(
      edit.execute(ALICE, uuid(1), { place: { label: "x", lon: 1 } })
    ).rejects.toBeInstanceOf(ValidationError);
    await expect(
      edit.execute(ALICE, uuid(1), {
        momentAt: new Date(clock.now().getTime() + 600_000),
      })
    ).rejects.toBeInstanceOf(ValidationError);
  });
});

describe("DeleteMomentUseCase", () => {
  it("soft-deletes the author's moment, and its photos go with it", async () => {
    const { remove, moments, access } = setup(1);

    await remove.execute(ALICE, uuid(1));

    expect(moments.rows[0]!.deletedAt).not.toBeNull();
    await expect(access.canRead("photo-1", BOB)).resolves.toBe("DENIED");
    await expect(remove.execute(ALICE, uuid(1))).rejects.toBeInstanceOf(
      NotFoundError
    );
  });

  it("forbids another member and hides the moment from an outsider", async () => {
    const { remove, moments } = setup(1);

    await expect(remove.execute(BOB, uuid(1))).rejects.toBeInstanceOf(
      ForbiddenError
    );
    await expect(remove.execute(OUTSIDER, uuid(1))).rejects.toBeInstanceOf(
      NotFoundError
    );
    expect(moments.rows[0]!.deletedAt).toBeNull();
  });
});

describe("DeleteMomentUseCase inbox cleanup (#43)", () => {
  it("drops notifications about the moment in the same transaction", async () => {
    const { remove, notifications } = setup(1);
    await remove.execute(ALICE, uuid(1));
    expect(notifications.deleted).toEqual([{ entityId: uuid(1), tx: TX }]);
  });

  it("drops nothing when the delete is refused", async () => {
    const { remove, notifications } = setup(1);
    await expect(remove.execute(BOB, uuid(1))).rejects.toBeInstanceOf(
      ForbiddenError
    );
    expect(notifications.deleted).toEqual([]);
  });
});
