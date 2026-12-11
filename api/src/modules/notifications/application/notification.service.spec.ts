import { FixedClock, InMemoryNotificationRepository } from "./fakes.js";
import { NotificationService } from "./notification.service.js";

const family = "family";

function setup() {
  const repository = new InMemoryNotificationRepository();
  repository.members.set(family, ["anh", "bao", "tuan"]);
  const clock = new FixedClock();
  return {
    repository,
    clock,
    port: new NotificationService(repository, clock),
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

it("returns the rows it created or collapsed into, and none for a deduplicated replay", async () => {
  const { repository, port } = setup();
  const dm = {
    type: "DM_RECEIVED" as const,
    familyId: family,
    actorId: "bao",
    entityId: "message-1",
    parentId: "dm-1",
    recipientIds: ["anh"],
  };
  const group = {
    type: "GROUP_MESSAGES" as const,
    familyId: family,
    actorId: "bao",
    entityId: "group-1",
    recipientIds: ["anh"],
  };

  const created = await port.notify(dm);
  expect(created).toEqual([
    { recipientId: "anh", notificationId: repository.rows[0].id },
  ]);
  expect(await port.notify(dm)).toEqual([]);

  const first = await port.notify(group);
  expect(await port.notify(group)).toEqual(first);
});

it("gives every help message a row of its own: a replay adds nothing and another message never collapses into it", async () => {
  const { repository, port } = setup();
  for (const entityId of ["message-1", "message-2", "message-1"]) {
    await port.notify({
      type: "HELP_REQUESTED",
      familyId: family,
      actorId: "bao",
      entityId,
      parentId: "conversation-1",
    });
  }
  const anh = repository.rows.filter((r) => r.recipientId === "anh");
  expect(anh).toEqual([
    expect.objectContaining({
      eventType: "HELP_REQUESTED",
      entityType: "MESSAGE",
      entityId: "message-1",
      parentId: "conversation-1",
      count: 1,
    }),
    expect.objectContaining({ entityId: "message-2", count: 1 }),
  ]);
});
