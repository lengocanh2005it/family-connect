import { PrismaService } from "../src/infrastructure/prisma/prisma.service.js";
import { PrismaTransactionRunner } from "../src/infrastructure/prisma/prisma-transaction.runner.js";
import { NotificationService } from "../src/modules/notifications/application/notification.service.js";
import { InboxService } from "../src/modules/notifications/application/inbox.service.js";
import { PrismaNotificationRepository } from "../src/modules/notifications/infrastructure/prisma-notification.repository.js";
import { SystemClock } from "../src/shared/clock.js";

describe("NotificationPort with PostgreSQL", () => {
  const prisma = new PrismaService();
  const repository = new PrismaNotificationRepository(prisma);
  const port = new NotificationService(repository, new SystemClock());
  const inbox = new InboxService(repository, new SystemClock());
  const ids = {
    family: crypto.randomUUID(),
    anh: crypto.randomUUID(),
    bao: crypto.randomUUID(),
    tuan: crypto.randomUUID(),
    left: crypto.randomUUID(),
    outsider: crypto.randomUUID(),
  };
  const profiles = [ids.anh, ids.bao, ids.tuan, ids.left, ids.outsider];
  const rows = (where: object = {}) =>
    prisma.notification.findMany({
      where: { family_id: ids.family, ...where },
      orderBy: { created_at: "asc" },
    });

  beforeAll(async () => {
    await prisma.$connect();
    await prisma.profile.createMany({
      data: profiles.map((id) => ({
        id,
        email: `${id}@example.test`,
        password_hash: "test-only-hash",
        display_name: "Integration profile",
      })),
    });
    await prisma.family.create({ data: { id: ids.family, name: "Family" } });
    await prisma.familyMember.createMany({
      data: [ids.anh, ids.bao, ids.tuan, ids.left].map((user_id) => ({
        family_id: ids.family,
        user_id,
        role: user_id === ids.anh ? ("OWNER" as const) : ("MEMBER" as const),
        status:
          user_id === ids.left ? ("INACTIVE" as const) : ("ACTIVE" as const),
      })),
    });
  });

  afterEach(() =>
    prisma.notification.deleteMany({ where: { family_id: ids.family } })
  );

  afterAll(async () => {
    await prisma.family.deleteMany({ where: { id: ids.family } });
    await prisma.profile.deleteMany({ where: { id: { in: profiles } } });
    await prisma.$disconnect();
  });

  it("writes only for active members other than the actor", async () => {
    await port.notify({
      type: "MEMBER_JOINED",
      familyId: ids.family,
      actorId: ids.tuan,
      entityId: ids.tuan,
    });
    await port.notify({
      type: "DM_RECEIVED",
      familyId: ids.family,
      actorId: ids.bao,
      entityId: crypto.randomUUID(),
      recipientIds: [ids.outsider, ids.left],
    });
    const written = await rows();
    expect(written.map((r) => r.recipient_id).sort()).toEqual(
      [ids.anh, ids.bao].sort()
    );
    expect(written[0]).toMatchObject({
      event_type: "MEMBER_JOINED",
      entity_type: "PROFILE",
      actor_id: ids.tuan,
      count: 1,
      read_at: null,
    });
  });

  it("dedups concurrent replays of one event to one row", async () => {
    const event = {
      type: "COMMENT_ADDED" as const,
      familyId: ids.family,
      actorId: ids.bao,
      entityId: crypto.randomUUID(),
      parentId: crypto.randomUUID(),
      recipientIds: [ids.anh],
    };
    await Promise.all([port.notify(event), port.notify(event)]);
    await port.notify(event);
    expect(await rows()).toEqual([
      expect.objectContaining({ recipient_id: ids.anh, count: 1 }),
    ]);
  });

  it("collapses concurrent group messages into one row per recipient", async () => {
    const conversation = crypto.randomUUID();
    const times = [1, 5, 3, 2, 4].map(
      (s) => new Date(`2026-12-01T08:00:0${s}Z`)
    );
    await Promise.all(
      times.map((occurredAt) =>
        port.notify({
          type: "GROUP_MESSAGES",
          familyId: ids.family,
          actorId: ids.bao,
          entityId: conversation,
          occurredAt,
        })
      )
    );
    const written = await rows({ recipient_id: ids.anh });
    expect(written).toEqual([
      expect.objectContaining({
        count: 5,
        latest_at: new Date("2026-12-01T08:00:05Z"),
        entity_type: "CONVERSATION",
      }),
    ]);
  });

  it("keeps the actor of the latest group message when events arrive out of order", async () => {
    const conversation = crypto.randomUUID();
    const groupMessage = (actorId: string, second: number) =>
      port.notify({
        type: "GROUP_MESSAGES",
        familyId: ids.family,
        actorId,
        entityId: conversation,
        occurredAt: new Date(`2026-12-01T08:00:0${second}Z`),
        recipientIds: [ids.anh],
      });
    await groupMessage(ids.bao, 1);
    await groupMessage(ids.tuan, 5);
    // An older event from Bảo that arrives last must not take over the row.
    await groupMessage(ids.bao, 3);

    expect(await rows({ recipient_id: ids.anh })).toEqual([
      expect.objectContaining({
        count: 3,
        actor_id: ids.tuan,
        latest_at: new Date("2026-12-01T08:00:05Z"),
      }),
    ]);
  });

  it("starts a new group row once the chat is opened", async () => {
    const conversation = crypto.randomUUID();
    const message = {
      type: "GROUP_MESSAGES" as const,
      familyId: ids.family,
      actorId: ids.bao,
      entityId: conversation,
      recipientIds: [ids.anh],
    };
    await port.notify(message);
    await port.notify(message);
    await port.conversationRead(ids.anh, conversation);
    await port.notify(message);
    const written = await rows();
    expect(written.map((r) => [r.count, r.read_at === null])).toEqual([
      [2, false],
      [1, true],
    ]);
  });

  it("soft-deletes notifications for a deleted entity or parent, releasing the dedup key", async () => {
    const moment = crypto.randomUUID();
    await port.notify({
      type: "COMMENT_ADDED",
      familyId: ids.family,
      actorId: ids.bao,
      entityId: crypto.randomUUID(),
      parentId: moment,
    });
    const transactions = new PrismaTransactionRunner(prisma);
    await transactions.run((tx) => port.entityDeleted(moment, tx));
    // Kept as tombstones for GET /notifications/changes (W3-B6).
    const kept = await rows();
    expect(kept.length).toBeGreaterThan(0);
    for (const row of kept) {
      expect(row).toMatchObject({
        deleted_at: expect.any(Date),
        dedup_key: null,
      });
    }
  });

  describe("inbox", () => {
    const conversationOf = (family: string) =>
      prisma.conversation.create({
        data: { family_id: family, type: "GROUP", group_family_id: family },
      });

    afterEach(async () => {
      await prisma.moment.deleteMany({ where: { family_id: ids.family } });
      await prisma.conversation.deleteMany({
        where: { family_id: ids.family },
      });
    });

    it("pages newest first across rows that share a timestamp", async () => {
      const at = new Date("2026-12-01T08:00:00Z");
      for (let i = 0; i < 3; i++)
        await port.notify({
          type: "MEMBER_JOINED",
          familyId: ids.family,
          actorId: ids.bao,
          entityId: ids.bao,
          recipientIds: [ids.anh],
          occurredAt: at,
        });
      await port.notify({
        type: "MEMBER_JOINED",
        familyId: ids.family,
        actorId: ids.tuan,
        entityId: ids.tuan,
        recipientIds: [ids.anh],
        occurredAt: at,
      });
      const first = await inbox.list(ids.anh, 1);
      const second = await inbox.list(ids.anh, 1, first.nextCursor!);
      expect(second.nextCursor).toBeNull();
      const seen = [...first.items, ...second.items];
      expect(new Set(seen.map((i) => i.id)).size).toBe(2);
      expect(seen[0]).toMatchObject({
        actorDisplayName: "Integration profile",
        count: 1,
        readAt: null,
      });
      expect(await inbox.unreadCount(ids.anh)).toBe(2);
    });

    it("skips a notification whose target was deleted", async () => {
      const moment = await prisma.moment.create({
        data: {
          family_id: ids.family,
          author_id: ids.anh,
          request_id: crypto.randomUUID(),
        },
      });
      const comment = (author: string) =>
        prisma.momentComment.create({
          data: { moment_id: moment.id, author_id: author, body: "Hi" },
        });
      const kept = await comment(ids.bao);
      const deleted = await comment(ids.tuan);
      for (const c of [kept, deleted])
        await port.notify({
          type: "COMMENT_ADDED",
          familyId: ids.family,
          actorId: c.author_id,
          entityId: c.id,
          parentId: moment.id,
          recipientIds: [ids.anh],
        });
      await prisma.momentComment.update({
        where: { id: deleted.id },
        data: { deleted_at: new Date() },
      });

      const listed = await inbox.list(ids.anh, 10);
      expect(listed.items.map((i) => i.entityId)).toEqual([kept.id]);
      expect(await inbox.unreadCount(ids.anh)).toBe(1);

      // The parent moment going away hides the comment row too.
      await prisma.moment.update({
        where: { id: moment.id },
        data: { deleted_at: new Date() },
      });
      expect((await inbox.list(ids.anh, 10)).items).toEqual([]);
      expect(await inbox.unreadCount(ids.anh)).toBe(0);
    });

    it("skips a direct message once it is deleted", async () => {
      const conversation = await conversationOf(ids.family);
      const message = await prisma.message.create({
        data: {
          conversation_id: conversation.id,
          sender_id: ids.bao,
          client_message_id: crypto.randomUUID(),
          body: "Synthetic",
        },
      });
      await port.notify({
        type: "DM_RECEIVED",
        familyId: ids.family,
        actorId: ids.bao,
        entityId: message.id,
        parentId: conversation.id,
        recipientIds: [ids.anh],
      });
      expect((await inbox.list(ids.anh, 10)).items).toHaveLength(1);
      await prisma.message.update({
        where: { id: message.id },
        data: { deleted_at: new Date() },
      });
      expect((await inbox.list(ids.anh, 10)).items).toEqual([]);
    });

    // Leaving archives the leaver's DMs (left_at) and a rejoin does not reopen
    // them, so chat answers 404 for that conversation (W2-N5, #30).
    it("skips a direct message in a DM the recipient has left", async () => {
      const conversation = await prisma.conversation.create({
        data: {
          family_id: ids.family,
          type: "DIRECT",
          direct_pair_key: crypto.randomUUID(),
          members: { create: [{ user_id: ids.anh }, { user_id: ids.bao }] },
        },
      });
      // Bảo writes to Anh and Anh answers: one row for each of them.
      for (const [sender, recipient] of [
        [ids.bao, ids.anh],
        [ids.anh, ids.bao],
      ] as const) {
        const message = await prisma.message.create({
          data: {
            conversation_id: conversation.id,
            sender_id: sender,
            client_message_id: crypto.randomUUID(),
            body: "Synthetic",
          },
        });
        await port.notify({
          type: "DM_RECEIVED",
          familyId: ids.family,
          actorId: sender,
          entityId: message.id,
          parentId: conversation.id,
          recipientIds: [recipient],
        });
      }
      const [row] = await rows({ recipient_id: ids.anh });
      expect((await inbox.list(ids.anh, 10)).items).toHaveLength(1);

      await prisma.conversationMember.update({
        where: {
          conversation_id_user_id: {
            conversation_id: conversation.id,
            user_id: ids.anh,
          },
        },
        data: { left_at: new Date() },
      });

      expect((await inbox.list(ids.anh, 10)).items).toEqual([]);
      expect(await inbox.unreadCount(ids.anh)).toBe(0);
      await expect(inbox.markRead(ids.anh, row!.id)).rejects.toThrow();
      // The member who stayed still has the thread, so their row stays.
      expect((await inbox.list(ids.bao, 10)).items).toHaveLength(1);
    });

    it("lists a group row until the conversation is gone", async () => {
      const conversation = await conversationOf(ids.family);
      await port.notify({
        type: "GROUP_MESSAGES",
        familyId: ids.family,
        actorId: ids.bao,
        entityId: conversation.id,
        recipientIds: [ids.anh],
      });
      expect((await inbox.list(ids.anh, 10)).items).toHaveLength(1);
      await prisma.conversation.delete({ where: { id: conversation.id } });
      expect((await inbox.list(ids.anh, 10)).items).toEqual([]);
    });

    it("marks only the caller's rows read, and closes group rows", async () => {
      const conversation = await conversationOf(ids.family);
      const message = {
        type: "GROUP_MESSAGES" as const,
        familyId: ids.family,
        actorId: ids.tuan,
        entityId: conversation.id,
      };
      await port.notify(message);
      const [anhs] = (await inbox.list(ids.anh, 1)).items;

      await expect(inbox.markRead(ids.bao, anhs.id)).rejects.toThrow(
        "Not found"
      );
      await inbox.markRead(ids.anh, anhs.id);
      await inbox.markRead(ids.anh, anhs.id);
      await port.notify(message);

      expect(
        (await inbox.list(ids.anh, 10)).items.map((i) => i.readAt === null)
      ).toEqual([true, false]);
      expect(await inbox.unreadCount(ids.bao)).toBe(1);
      await inbox.markAllRead(ids.anh);
      expect(await inbox.unreadCount(ids.anh)).toBe(0);
      expect(await inbox.unreadCount(ids.bao)).toBe(1);
    });
  });
});
