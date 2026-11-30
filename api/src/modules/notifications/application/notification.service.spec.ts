import type {
  TransactionContext,
  TransactionRunner,
} from "../../../shared/transaction-runner.js";
import type { HintPublisher } from "../../realtime/application/hint-publisher.js";
import type { ProfileHint } from "../../realtime/application/hint.js";
import { FixedClock, InMemoryNotificationRepository } from "./fakes.js";
import { NotificationService } from "./notification.service.js";

const family = "family";

/** Runs after-commit callbacks when `commit()` is called, or at once without a transaction. */
function fakeTransactions() {
  const waiting: (() => void)[] = [];
  const runner: TransactionRunner = {
    run: (work) => work({}),
    afterCommit(transaction, callback) {
      if (transaction) waiting.push(callback);
      else callback();
    },
  };
  return { runner, commit: () => waiting.splice(0).forEach((cb) => cb()) };
}

function setup() {
  const repository = new InMemoryNotificationRepository();
  repository.members.set(family, ["anh", "bao", "tuan"]);
  const clock = new FixedClock();
  const transactions = fakeTransactions();
  const hints: { profileIds: string[]; hint: ProfileHint }[] = [];
  const publisher = {
    publishToProfiles: (profileIds: string[], hint: ProfileHint) =>
      hints.push({ profileIds, hint }),
  } as unknown as HintPublisher;
  return {
    repository,
    clock,
    hints,
    transactions,
    port: new NotificationService(
      repository,
      repository,
      clock,
      transactions.runner,
      publisher
    ),
  };
}

it("writes one row per recipient with the entity type fixed by the event", async () => {
  const { repository, port, clock } = setup();
  await port.notify({
    type: "COMMENT_ADDED",
    familyId: family,
    actorId: "bao",
    entityId: "comment-1",
    parentId: "moment-1",
    recipientIds: ["anh"],
  });
  expect(repository.rows).toEqual([
    expect.objectContaining({
      recipientId: "anh",
      eventType: "COMMENT_ADDED",
      entityType: "COMMENT",
      entityId: "comment-1",
      parentId: "moment-1",
      actorId: "bao",
      count: 1,
      latestAt: clock.current,
      dedupKey: "COMMENT_ADDED:comment-1",
    }),
  ]);
});

it("notifies every active member but the actor when recipients are omitted", async () => {
  const { repository, port } = setup();
  await port.notify({
    type: "MEMBER_JOINED",
    familyId: family,
    actorId: "tuan",
    entityId: "tuan",
  });
  expect(repository.rows.map((r) => r.recipientId)).toEqual(["anh", "bao"]);
});

it("never notifies the actor or someone outside the family", async () => {
  const { repository, port } = setup();
  await port.notify({
    type: "DM_RECEIVED",
    familyId: family,
    actorId: "bao",
    entityId: "message-1",
    recipientIds: ["bao", "outsider"],
  });
  expect(repository.rows).toEqual([]);
});

it("dedups a replayed event to one row per recipient", async () => {
  const { repository, port } = setup();
  const event = {
    type: "CHECKIN_CREATED" as const,
    familyId: family,
    actorId: "bao",
    entityId: "checkin-1",
    recipientIds: ["anh", "anh"],
  };
  await port.notify(event);
  await port.notify(event);
  expect(repository.rows).toHaveLength(1);
  expect(repository.rows[0].count).toBe(1);
});

it("collapses group messages into one row per recipient and conversation", async () => {
  const { repository, port, clock } = setup();
  const first = clock.current;
  for (let i = 0; i < 5; i++) {
    clock.current = new Date(first.getTime() + i * 1000);
    await port.notify({
      type: "GROUP_MESSAGES",
      familyId: family,
      actorId: i % 2 ? "tuan" : "bao",
      entityId: "conversation-1",
    });
  }
  const anh = repository.rows.filter((r) => r.recipientId === "anh");
  expect(anh).toEqual([
    expect.objectContaining({ count: 5, latestAt: clock.current }),
  ]);
  expect(repository.rows).toHaveLength(3);
});

it("removes notifications about a deleted entity or its parent", async () => {
  const { repository, port } = setup();
  await port.notify({
    type: "COMMENT_ADDED",
    familyId: family,
    actorId: "bao",
    entityId: "comment-1",
    parentId: "moment-1",
  });
  await port.notify({
    type: "CHECKIN_CREATED",
    familyId: family,
    actorId: "bao",
    entityId: "checkin-1",
  });
  await port.entityDeleted("moment-1");
  expect(repository.rows.map((r) => r.entityId)).toEqual([
    "checkin-1",
    "checkin-1",
  ]);
});

describe("notification.created hint", () => {
  const groupMessage = {
    type: "GROUP_MESSAGES" as const,
    familyId: family,
    actorId: "bao",
    entityId: "conversation-1",
  };

  it("hints each recipient's profile with its own notification id", async () => {
    const { repository, port, hints, clock } = setup();
    await port.notify(groupMessage);
    expect(hints).toEqual(
      repository.rows.map((row) => ({
        profileIds: [row.recipientId],
        hint: {
          type: "notification.created",
          notificationId: row.id,
          occurredAt: clock.current,
        },
      }))
    );
    expect(hints).toHaveLength(2);
  });

  it("hints again when a group row collapses, but not on a dedup no-op", async () => {
    const { port, hints } = setup();
    await port.notify(groupMessage);
    await port.notify(groupMessage);
    const checkin = {
      type: "CHECKIN_CREATED" as const,
      familyId: family,
      actorId: "bao",
      entityId: "checkin-1",
      recipientIds: ["anh"],
    };
    await port.notify(checkin);
    await port.notify(checkin);
    expect(hints).toHaveLength(5);
  });

  it("waits for the caller's transaction to commit", async () => {
    const { port, hints, transactions } = setup();
    await port.notify(groupMessage, {} as TransactionContext);
    expect(hints).toEqual([]);
    transactions.commit();
    expect(hints).toHaveLength(2);
  });
});
