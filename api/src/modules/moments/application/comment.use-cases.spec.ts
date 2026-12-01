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
import { UuidGenerator } from "../../../shared/id-generator.js";
import { InMemoryComments } from "./comment.fakes.js";
import {
  AddCommentUseCase,
  DeleteCommentUseCase,
  EditCommentUseCase,
  ListCommentsUseCase,
} from "./comment.use-cases.js";
import {
  inlineTransactions,
  RecordingNotifications,
  TX,
} from "./events.fakes.js";
import { InMemoryMoments } from "./moment.fakes.js";

const FAMILY = "family-1";
const OTHER_FAMILY = "family-2";
const ALICE = "alice";
const BOB = "bob";
const OUTSIDER = "mallory";
const MOMENT = "moment-1";
const T0 = new Date("2026-12-01T09:00:00Z");

function setup() {
  const families = new FakeFamilyRepository();
  families.addMember(FAMILY, ALICE);
  families.addMember(FAMILY, BOB);
  families.addMember(OTHER_FAMILY, OUTSIDER);
  const policy = new FamilyAccessPolicy(families);
  const moments = new InMemoryMoments(families);
  moments.rows.push({
    id: MOMENT,
    familyId: FAMILY,
    authorId: ALICE,
    requestId: "req-m",
    caption: null,
    place: null,
    mediaIds: ["photo-1"],
    momentAt: T0,
    createdAt: T0,
    updatedAt: T0,
    deletedAt: null,
    reactions: [],
  });
  const comments = new InMemoryComments(moments);
  const clock = new FakeClock(T0);
  // Cursors carry a UUID, so ids must be real UUIDs.
  const ids = new UuidGenerator();
  const notifications = new RecordingNotifications();
  return {
    moments,
    comments,
    clock,
    notifications,
    add: new AddCommentUseCase(
      policy,
      moments,
      comments,
      ids,
      clock,
      inlineTransactions,
      notifications
    ),
    list: new ListCommentsUseCase(policy, moments, comments),
    edit: new EditCommentUseCase(policy, comments, clock),
    remove: new DeleteCommentUseCase(
      policy,
      comments,
      clock,
      inlineTransactions,
      notifications
    ),
  };
}

const comment = (overrides: Record<string, unknown> = {}) => ({
  callerId: BOB,
  momentId: MOMENT,
  requestId: "req-1",
  body: "Lovely!",
  ...overrides,
});

describe("AddCommentUseCase", () => {
  it("adds a trimmed comment by the caller", async () => {
    const { add } = setup();

    const { comment: stored, created } = await add.execute(
      comment({ body: "  Lovely!  " })
    );

    expect(created).toBe(true);
    expect(stored).toMatchObject({
      momentId: MOMENT,
      authorId: BOB,
      body: "Lovely!",
      createdAt: T0,
    });
  });

  it("returns the first comment when the same requestId is retried", async () => {
    const { add, comments } = setup();
    const first = await add.execute(comment());

    const retry = await add.execute(comment());

    expect(retry).toEqual({ comment: first.comment, created: false });
    expect(comments.rows).toHaveLength(1);
  });

  it("rejects a requestId reused for another body", async () => {
    const { add } = setup();
    await add.execute(comment());

    await expect(add.execute(comment({ body: "Other" }))).rejects.toMatchObject(
      { code: "REQUEST_ID_CONFLICT" }
    );
  });

  it("returns 404 to an outsider and on a deleted moment", async () => {
    const { add, moments, comments } = setup();

    await expect(
      add.execute(comment({ callerId: OUTSIDER }))
    ).rejects.toBeInstanceOf(NotFoundError);
    moments.rows[0]!.deletedAt = T0;
    await expect(add.execute(comment())).rejects.toBeInstanceOf(NotFoundError);
    expect(comments.rows).toHaveLength(0);
  });

  it("rejects a blank body", async () => {
    const { add } = setup();

    await expect(add.execute(comment({ body: "   " }))).rejects.toBeInstanceOf(
      ValidationError
    );
  });
});

describe("ListCommentsUseCase", () => {
  it("pages oldest first, without deleted comments", async () => {
    const { add, list, clock, comments } = setup();
    for (let n = 1; n <= 4; n++) {
      clock.advance(1000);
      await add.execute(comment({ requestId: `req-${n}`, body: `c${n}` }));
    }
    comments.rows[1]!.deletedAt = T0;

    const first = await list.execute(ALICE, MOMENT, { limit: 2 });
    const second = await list.execute(ALICE, MOMENT, {
      limit: 2,
      cursor: first.nextCursor!,
    });

    expect([...first.items, ...second.items].map((c) => c.body)).toEqual([
      "c1",
      "c3",
      "c4",
    ]);
    expect(second.nextCursor).toBeNull();
  });

  it("returns 404 to an outsider before reading the cursor", async () => {
    const { list } = setup();

    await expect(
      list.execute(OUTSIDER, MOMENT, { cursor: "garbage" })
    ).rejects.toBeInstanceOf(NotFoundError);
    await expect(
      list.execute(BOB, MOMENT, { cursor: "garbage" })
    ).rejects.toBeInstanceOf(ValidationError);
  });
});

describe("EditCommentUseCase and DeleteCommentUseCase", () => {
  it("let the author edit and soft-delete their own comment", async () => {
    const { add, edit, remove, clock, comments } = setup();
    const { comment: stored } = await add.execute(comment());
    clock.advance(5000);

    const edited = await edit.execute(BOB, MOMENT, stored.id, " Edited ");
    await remove.execute(BOB, MOMENT, stored.id);

    expect(edited).toMatchObject({ body: "Edited", updatedAt: clock.now() });
    expect(comments.rows[0]!.deletedAt).toEqual(clock.now());
    await expect(remove.execute(BOB, MOMENT, stored.id)).rejects.toBeInstanceOf(
      NotFoundError
    );
  });

  it("forbid another member, even the moment's author, and hide from an outsider", async () => {
    const { add, edit, remove, comments } = setup();
    const { comment: stored } = await add.execute(comment());

    await expect(
      edit.execute(ALICE, MOMENT, stored.id, "x")
    ).rejects.toBeInstanceOf(ForbiddenError);
    await expect(
      remove.execute(ALICE, MOMENT, stored.id)
    ).rejects.toBeInstanceOf(ForbiddenError);
    await expect(
      edit.execute(OUTSIDER, MOMENT, stored.id, "x")
    ).rejects.toBeInstanceOf(NotFoundError);
    await expect(
      remove.execute(OUTSIDER, MOMENT, stored.id)
    ).rejects.toBeInstanceOf(NotFoundError);
    expect(comments.rows[0]).toMatchObject({
      body: "Lovely!",
      deletedAt: null,
    });
  });
});

describe("comment notifications (#43)", () => {
  it("tells the moment author once, in the insert transaction", async () => {
    const { add, notifications } = setup();
    const { comment: added } = await add.execute(comment());
    await add.execute(comment());
    expect(notifications.notified).toEqual([
      {
        command: {
          type: "COMMENT_ADDED",
          familyId: FAMILY,
          actorId: BOB,
          entityId: added.id,
          parentId: MOMENT,
          recipientIds: [ALICE],
          occurredAt: T0,
        },
        tx: TX,
      },
    ]);
  });

  it("does not notify the author about their own comment", async () => {
    const { add, notifications } = setup();
    await add.execute(comment({ callerId: ALICE }));
    expect(notifications.notified).toEqual([]);
  });

  it("drops the inbox row with the comment, in the same transaction", async () => {
    const { add, remove, notifications } = setup();
    const { comment: added } = await add.execute(comment());
    await remove.execute(BOB, MOMENT, added.id);
    expect(notifications.deleted).toEqual([{ entityId: added.id, tx: TX }]);
  });
});
