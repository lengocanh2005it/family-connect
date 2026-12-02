import { PrismaService } from "../src/infrastructure/prisma/prisma.service.js";

// Proves the chat tables enforce their invariants in PostgreSQL itself, so a
// racing or buggy caller cannot create duplicates (F16, F17, T13).
const UNIQUE_VIOLATION = { code: "P2002" };

describe("Chat schema constraints", () => {
  const prisma = new PrismaService();
  const run = crypto.randomUUID();
  let familyId: string;
  let aliceId: string;
  let bobId: string;

  const profile = (name: string) =>
    prisma.profile.create({
      data: {
        email: `chat-${name}-${run}@example.test`,
        password_hash: "hash",
        display_name: name,
      },
    });

  beforeAll(async () => {
    await prisma.$connect();
    aliceId = (await profile("alice")).id;
    bobId = (await profile("bob")).id;
    familyId = (await prisma.family.create({ data: { name: "Chat" } })).id;
  });

  afterAll(async () => {
    // If beforeAll failed part-way, some ids are unset. Prisma drops an
    // undefined filter, so an unguarded deleteMany would delete every row.
    if (familyId) {
      await prisma.family.deleteMany({ where: { id: familyId } });
    }
    const profileIds = [aliceId, bobId].filter(Boolean);
    if (profileIds.length > 0) {
      await prisma.profile.deleteMany({ where: { id: { in: profileIds } } });
    }
    await prisma.$disconnect();
  });

  it("keeps one group conversation per family", async () => {
    const group = {
      family_id: familyId,
      type: "GROUP" as const,
      group_family_id: familyId,
    };
    await prisma.conversation.create({ data: group });

    const duplicate = prisma.conversation.create({ data: group });

    await expect(duplicate).rejects.toMatchObject(UNIQUE_VIOLATION);
  });

  it("rejects a group row whose group key is not its own family", async () => {
    const other = await prisma.family.create({ data: { name: "Other" } });
    try {
      await expect(
        prisma.conversation.create({
          data: {
            family_id: familyId,
            type: "GROUP",
            group_family_id: other.id,
          },
        })
      ).rejects.toThrow(/conversations_type_keys_check/);
    } finally {
      await prisma.family.delete({ where: { id: other.id } });
    }
  });

  it("rejects a group row without a group key", async () => {
    // A NULL group key would make the CHECK evaluate to NULL (which passes)
    // and the nullable unique index allows many NULLs, so a family could get
    // a second group conversation.
    await expect(
      prisma.conversation.create({
        data: { family_id: familyId, type: "GROUP" },
      })
    ).rejects.toThrow(/conversations_type_keys_check/);
  });

  it("keeps one direct conversation per pair within a family", async () => {
    const direct = {
      family_id: familyId,
      type: "DIRECT" as const,
      direct_pair_key: [aliceId, bobId].sort().join(":"),
    };
    await prisma.conversation.create({ data: direct });

    await expect(
      prisma.conversation.create({ data: direct })
    ).rejects.toMatchObject(UNIQUE_VIOLATION);
    await expect(
      prisma.conversation.create({
        data: { family_id: familyId, type: "DIRECT" },
      })
    ).rejects.toThrow(/conversations_type_keys_check/);
  });

  it("stores one message per sender and clientMessageId", async () => {
    const { id: conversationId } = await prisma.conversation.findUniqueOrThrow({
      where: { group_family_id: familyId },
    });
    const clientMessageId = crypto.randomUUID();
    const message = {
      conversation_id: conversationId,
      sender_id: aliceId,
      client_message_id: clientMessageId,
      body: "hi",
    };
    await prisma.message.create({ data: message });

    await expect(
      prisma.message.create({ data: message })
    ).rejects.toMatchObject(UNIQUE_VIOLATION);
    // The key is per sender: another member may reuse the same value.
    await expect(
      prisma.message.create({ data: { ...message, sender_id: bobId } })
    ).resolves.toMatchObject({ sender_id: bobId });
  });

  it("rejects a text message without a body", async () => {
    const { id: conversationId } = await prisma.conversation.findUniqueOrThrow({
      where: { group_family_id: familyId },
    });

    await expect(
      prisma.message.create({
        data: {
          conversation_id: conversationId,
          sender_id: aliceId,
          client_message_id: crypto.randomUUID(),
        },
      })
    ).rejects.toThrow(/messages_text_body_check/);
  });
});
