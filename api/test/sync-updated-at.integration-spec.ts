import { PrismaService } from "../src/infrastructure/prisma/prisma.service.js";

// Sync cursors are measured on the database clock (SyncClock), so `updated_at`
// must be stamped by that clock too. Prisma fills `@default(now())` with the
// API server's clock, which can run behind the database: a row stamped in
// the past would land behind a cursor already handed out and never be sent.
describe("Sync updated_at stamping (W3-B6)", () => {
  const prisma = new PrismaService();
  const run = crypto.randomUUID();
  const hourAgo = () => new Date(Date.now() - 3_600_000);
  let familyId: string;
  let userId: string;
  let conversationId: string;

  const databaseNow = async () => {
    const [row] = await prisma.$queryRaw<{ now: Date }[]>`
      SELECT clock_timestamp() AS now
    `;
    return row!.now;
  };

  beforeAll(async () => {
    await prisma.$connect();
    userId = (
      await prisma.profile.create({
        data: {
          email: `sync-${run}@example.test`,
          password_hash: "hash",
          display_name: "Sync",
        },
      })
    ).id;
    familyId = (await prisma.family.create({ data: { name: "Sync" } })).id;
    conversationId = (
      await prisma.conversation.create({
        data: { family_id: familyId, type: "GROUP", group_family_id: familyId },
      })
    ).id;
  });

  afterAll(async () => {
    // If beforeAll failed part-way, an id is unset. Prisma drops an undefined
    // filter, so an unguarded deleteMany would delete every row.
    if (familyId) {
      await prisma.family.deleteMany({ where: { id: familyId } });
    }
    if (userId) {
      await prisma.profile.deleteMany({ where: { id: userId } });
    }
    await prisma.$disconnect();
  });

  it("stamps a new message with the database clock, whatever the API sends", async () => {
    const before = await databaseNow();

    const message = await prisma.message.create({
      data: {
        conversation_id: conversationId,
        sender_id: userId,
        client_message_id: crypto.randomUUID(),
        body: "hi",
        // What Prisma sends when the API server's clock is an hour behind.
        created_at: hourAgo(),
        updated_at: hourAgo(),
      },
    });

    expect(message.updated_at.getTime()).toBeGreaterThanOrEqual(
      before.getTime()
    );
    expect(message.updated_at.getTime()).toBeLessThanOrEqual(
      (await databaseNow()).getTime() + 1
    );
    expect(message.created_at).toEqual(message.updated_at);
  });

  it("stamps a new membership with the database clock, whatever the API sends", async () => {
    const before = await databaseNow();

    const member = await prisma.familyMember.create({
      data: {
        family_id: familyId,
        user_id: userId,
        role: "OWNER",
        updated_at: hourAgo(),
      },
    });

    expect(member.updated_at.getTime()).toBeGreaterThanOrEqual(
      before.getTime()
    );
  });

  it("restamps an update, but keeps an updated_at the update sets itself", async () => {
    const where = {
      family_id_user_id: { family_id: familyId, user_id: userId },
    };
    const before = await databaseNow();

    const touched = await prisma.familyMember.update({
      where,
      data: { role: "OWNER" },
    });
    const pinned = new Date(before.getTime() + 60_000);
    const kept = await prisma.familyMember.update({
      where,
      data: { updated_at: pinned },
    });

    expect(touched.updated_at.getTime()).toBeGreaterThanOrEqual(
      before.getTime()
    );
    expect(kept.updated_at).toEqual(pinned);
  });

  it("stamps a new notification with the database clock, whatever the API sends", async () => {
    const before = await databaseNow();

    const notification = await prisma.notification.create({
      data: {
        recipient_id: userId,
        family_id: familyId,
        event_type: "MEMBER_JOINED",
        entity_type: "PROFILE",
        entity_id: userId,
        latest_at: new Date(),
        updated_at: hourAgo(),
      },
    });

    expect(notification.updated_at.getTime()).toBeGreaterThanOrEqual(
      before.getTime()
    );
  });
});
