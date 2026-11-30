import { FixedClock, InMemoryNotificationRepository } from "./fakes.js";
import {
  CountUnreadNotificationsUseCase,
  inboxCursor,
  ListNotificationsUseCase,
  MarkAllNotificationsReadUseCase,
  MarkNotificationReadUseCase,
} from "./inbox.use-cases.js";
import type { NotifyCommand } from "./notification.port.js";
import { NotificationService } from "./notification.service.js";
import { RealtimeHub } from "../../realtime/application/realtime-hub.js";

const family = "family";

function setup() {
  const repository = new InMemoryNotificationRepository();
  repository.members.set(family, ["anh", "bao", "tuan"]);
  repository.displayNames.set("bao", "Bảo");
  const clock = new FixedClock();
  const tick = () => (clock.current = new Date(clock.current.getTime() + 1000));
  const port = new NotificationService(
    repository,
    repository,
    clock,
    { run: (work) => work({}), afterCommit: (_t, callback) => callback() },
    new RealtimeHub()
  );
  return {
    repository,
    tick,
    port,
    notify: (command: Partial<NotifyCommand> = {}) =>
      port.notify({
        type: "CHECKIN_CREATED",
        familyId: family,
        actorId: "bao",
        entityId: `checkin-${tick().getTime()}`,
        recipientIds: ["anh"],
        ...command,
      }),
    list: new ListNotificationsUseCase(repository),
    markRead: new MarkNotificationReadUseCase(repository, clock),
    markAll: new MarkAllNotificationsReadUseCase(repository, clock),
    unread: new CountUnreadNotificationsUseCase(repository),
  };
}

const groupMessage = {
  type: "GROUP_MESSAGES",
  entityId: "conversation-1",
  recipientIds: undefined,
} as const;

it("pages newest first with an opaque cursor", async () => {
  const { notify, list } = setup();
  for (let i = 0; i < 3; i++) await notify();
  const first = await list.execute("anh", 2);
  expect(first.items).toHaveLength(2);
  expect(first.items[0].latestAt > first.items[1].latestAt).toBe(true);
  expect(first.items[0].actorDisplayName).toBe("Bảo");
  const second = await list.execute("anh", 2, first.nextCursor!);
  expect(second).toEqual({ items: [expect.anything()], nextCursor: null });
  expect(second.items[0].latestAt < first.items[1].latestAt).toBe(true);
});

it("rejects a cursor that was not issued by the API", async () => {
  const { list } = setup();
  await expect(list.execute("anh", 20, "garbage")).rejects.toMatchObject({
    code: "VALIDATION_FAILED",
  });
  const position = { latestAt: new Date(), id: "a-uuid-it-is-not" };
  await expect(
    list.execute("anh", 20, inboxCursor.encode(position))
  ).rejects.toMatchObject({ code: "VALIDATION_FAILED" });
});

it("shows a recipient only their own notifications, and 404s on someone else's", async () => {
  const { notify, list, markRead, unread } = setup();
  await notify();
  const [mine] = (await list.execute("anh", 20)).items;
  expect((await list.execute("tuan", 20)).items).toEqual([]);
  await expect(markRead.execute("tuan", mine.id)).rejects.toMatchObject({
    code: "NOT_FOUND",
  });
  expect(await unread.execute("anh")).toBe(1);
});

it("hides notifications from a family the recipient has left", async () => {
  const { notify, list, repository, unread } = setup();
  await notify();
  repository.members.set(family, ["bao", "tuan"]);
  expect((await list.execute("anh", 20)).items).toEqual([]);
  expect(await unread.execute("anh")).toBe(0);
});

it("skips a notification whose target was deleted", async () => {
  const { notify, list, port } = setup();
  await notify({
    type: "COMMENT_ADDED",
    entityId: "comment-1",
    parentId: "moment-1",
  });
  await port.entityDeleted("moment-1");
  expect((await list.execute("anh", 20)).items).toEqual([]);
});

it("marks one, then all, read and counts unread", async () => {
  const { notify, list, markRead, markAll, unread } = setup();
  for (let i = 0; i < 3; i++) await notify();
  const [newest] = (await list.execute("anh", 20)).items;
  await markRead.execute("anh", newest.id);
  await markRead.execute("anh", newest.id);
  expect(await unread.execute("anh")).toBe(2);
  await markAll.execute("anh");
  expect(await unread.execute("anh")).toBe(0);
});

it("collapses five group messages into one row that updates in place", async () => {
  const { notify, list, unread } = setup();
  for (let i = 0; i < 5; i++) await notify(groupMessage);
  const { items } = await list.execute("anh", 20);
  expect(items).toEqual([
    expect.objectContaining({ eventType: "GROUP_MESSAGES", count: 5 }),
  ]);
  expect(await unread.execute("anh")).toBe(1);
});

it("opening the chat marks the row read and the next message starts a new row", async () => {
  const { notify, list, port } = setup();
  await notify(groupMessage);
  await notify(groupMessage);
  await notify({ type: "DM_RECEIVED", entityId: "m1", parentId: "dm-1" });
  await port.conversationOpened("anh", "conversation-1");
  await notify(groupMessage);
  const { items } = await list.execute("anh", 20);
  expect(items.map((i) => [i.eventType, i.count, i.readAt !== null])).toEqual([
    ["GROUP_MESSAGES", 1, false],
    ["DM_RECEIVED", 1, false],
    ["GROUP_MESSAGES", 2, true],
  ]);
});

it("marking a group row read from the inbox also starts a new row next time", async () => {
  const { notify, list, markRead } = setup();
  await notify(groupMessage);
  const [row] = (await list.execute("anh", 20)).items;
  await markRead.execute("anh", row.id);
  await notify(groupMessage);
  expect((await list.execute("anh", 20)).items).toHaveLength(2);
});
