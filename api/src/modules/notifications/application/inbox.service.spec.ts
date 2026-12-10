import {
  NotFoundError,
  ValidationError,
} from "../../../shared/domain-error.js";
import { FixedClock, InMemoryNotificationRepository } from "./fakes.js";
import { InboxService } from "./inbox.service.js";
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
    inbox: new InboxService(repository, clock),
  };
}

async function checkIns(
  { port, clock }: ReturnType<typeof setup>,
  count: number
) {
  const start = clock.current.getTime();
  for (let i = 0; i < count; i++) {
    clock.current = new Date(start + i * 1000);
    await port.notify({
      type: "CHECKIN_CREATED",
      familyId: family,
      actorId: "bao",
      entityId: `checkin-${i}`,
    });
  }
}

it("pages the recipient's inbox newest first with an opaque cursor", async () => {
  const ctx = setup();
  await checkIns(ctx, 3);

  const first = await ctx.inbox.list("anh", 2);
  expect(first.items.map((i) => i.entityId)).toEqual([
    "checkin-2",
    "checkin-1",
  ]);
  expect(first.nextCursor).toEqual(expect.any(String));

  const second = await ctx.inbox.list("anh", 2, first.nextCursor!);
  expect(second.items.map((i) => i.entityId)).toEqual(["checkin-0"]);
  expect(second.nextCursor).toBeNull();
});

it("rejects a cursor it did not issue", async () => {
  const { inbox } = setup();
  await expect(inbox.list("anh", 2, "not-a-cursor")).rejects.toThrow(
    ValidationError
  );
});

it("counts unread rows and marks one or all of them read", async () => {
  const ctx = setup();
  await checkIns(ctx, 3);
  const [newest] = (await ctx.inbox.list("anh", 1)).items;

  await ctx.inbox.markRead("anh", newest.id);
  expect(await ctx.inbox.unreadCount("anh")).toBe(2);
  expect(await ctx.inbox.unreadCount("tuan")).toBe(3);

  await ctx.inbox.markAllRead("anh");
  expect(await ctx.inbox.unreadCount("anh")).toBe(0);
  expect(await ctx.inbox.unreadCount("tuan")).toBe(3);
});

it("answers another recipient's notification id with not found", async () => {
  const ctx = setup();
  await checkIns(ctx, 1);
  const [anhs] = (await ctx.inbox.list("anh", 1)).items;
  await expect(ctx.inbox.markRead("tuan", anhs.id)).rejects.toThrow(
    NotFoundError
  );
});

it("hides rows from a family the recipient has left", async () => {
  const ctx = setup();
  await checkIns(ctx, 1);
  ctx.repository.members.set(family, ["bao", "tuan"]);
  expect((await ctx.inbox.list("anh", 10)).items).toEqual([]);
  expect(await ctx.inbox.unreadCount("anh")).toBe(0);
});

describe("group chat rows", () => {
  const groupMessage = (actorId: string) => ({
    type: "GROUP_MESSAGES" as const,
    familyId: family,
    actorId,
    entityId: "conversation-1",
  });

  it("opening the chat reads the row and the next message starts a new one", async () => {
    const ctx = setup();
    for (let i = 0; i < 5; i++) await ctx.port.notify(groupMessage("bao"));
    expect((await ctx.inbox.list("anh", 10)).items).toEqual([
      expect.objectContaining({ count: 5, readAt: null }),
    ]);

    await ctx.port.conversationRead("anh", "conversation-1");
    await ctx.port.notify(groupMessage("tuan"));

    expect((await ctx.inbox.list("anh", 10)).items).toEqual([
      expect.objectContaining({ count: 1, readAt: null, actorId: "tuan" }),
      expect.objectContaining({ count: 5, readAt: ctx.clock.current }),
    ]);
    expect(await ctx.inbox.unreadCount("anh")).toBe(1);
  });

  it("marking the row read from the inbox also closes it", async () => {
    const ctx = setup();
    await ctx.port.notify(groupMessage("bao"));
    const [row] = (await ctx.inbox.list("anh", 1)).items;
    await ctx.inbox.markRead("anh", row.id);
    await ctx.port.notify(groupMessage("bao"));
    expect((await ctx.inbox.list("anh", 10)).items).toHaveLength(2);
  });

  it("opening the chat also reads the DMs in it, for that reader only", async () => {
    const ctx = setup();
    await ctx.port.notify({
      type: "DM_RECEIVED",
      familyId: family,
      actorId: "bao",
      entityId: "message-1",
      parentId: "dm-1",
      recipientIds: ["anh"],
    });
    await ctx.port.notify(groupMessage("bao"));
    await ctx.port.conversationRead("anh", "dm-1");
    expect(await ctx.inbox.unreadCount("anh")).toBe(1);
    expect(await ctx.inbox.unreadCount("tuan")).toBe(1);
  });
});
