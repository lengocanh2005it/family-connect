import { PrismaService } from "../src/infrastructure/prisma/prisma.service.js";
import { PrismaTransactionRunner } from "../src/infrastructure/prisma/prisma-transaction.runner.js";
import { NotificationService } from "../src/modules/notifications/application/notification.service.js";
import { PrismaNotificationInboxRepository } from "../src/modules/notifications/infrastructure/prisma-notification-inbox.repository.js";
import { PrismaNotificationRepository } from "../src/modules/notifications/infrastructure/prisma-notification.repository.js";
import { RealtimeHub } from "../src/modules/realtime/application/realtime-hub.js";
import { SystemClock } from "../src/shared/clock.js";

describe("NotificationPort with PostgreSQL", () => {
  const prisma = new PrismaService();
  const port = new NotificationService(
    new PrismaNotificationRepository(prisma),
    new PrismaNotificationInboxRepository(prisma),
    new SystemClock(),
    new PrismaTransactionRunner(prisma),
    new RealtimeHub()
  );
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

  it("starts a new group row once the open one is closed", async () => {
    const conversation = crypto.randomUUID();
    const message = {
      type: "GROUP_MESSAGES" as const,
      familyId: ids.family,
      actorId: ids.bao,
      entityId: conversation,
      recipientIds: [ids.anh],
    };
    await port.notify(message);
    await port.conversationOpened(ids.anh, conversation);
    await port.notify(message);
    const written = await rows();
    expect(written.map((r) => [r.count, r.read_at === null])).toEqual([
      [1, false],
      [1, true],
    ]);
  });

  it("deletes notifications for a deleted entity or parent", async () => {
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
    // Soft deleted (sync sends a tombstone) and the dedup key released.
    expect(await rows({ deleted_at: null })).toEqual([]);
    const deleted = await rows();
    expect(deleted.length).toBeGreaterThan(0);
    for (const row of deleted) {
      expect(row).toMatchObject({
        deleted_at: expect.any(Date),
        dedup_key: null,
      });
    }
  });
});
