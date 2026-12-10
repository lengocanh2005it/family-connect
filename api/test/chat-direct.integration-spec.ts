import { PrismaService } from "../src/infrastructure/prisma/prisma.service.js";
import { PrismaChatRepository } from "../src/modules/chat/infrastructure/prisma-chat.repository.js";

// Both members of a pair open their DM at the same moment, each naming
// themselves first. The repository must not deadlock and must leave one
// conversation with two conversation members (F17). Many pairs race at once because
// a single race rarely hits the window. Each pair gets its own Family: the
// repository locks the Family row, so pairs sharing one Family would queue
// behind each other and time out waiting for a connection instead of racing.
const PAIRS = 60;

describe("Direct conversation get-or-create under concurrency", () => {
  const prisma = new PrismaService();
  const chat = new PrismaChatRepository(prisma);
  const run = crypto.randomUUID();
  const familyIds: string[] = [];
  const profileIds: string[] = [];

  beforeAll(async () => {
    await prisma.$connect();
    for (let i = 0; i < PAIRS * 2; i += 1) {
      const profile = await prisma.profile.create({
        data: {
          email: `dm-race-${i}-${run}@example.test`,
          password_hash: "hash",
          display_name: `User ${i}`,
        },
      });
      profileIds.push(profile.id);
    }
    for (let i = 0; i < PAIRS; i += 1) {
      const family = await prisma.family.create({
        data: { name: `DM race ${i}` },
      });
      familyIds.push(family.id);
      // The repository only opens a DM between ACTIVE members (#30).
      await prisma.familyMember.createMany({
        data: [profileIds[2 * i]!, profileIds[2 * i + 1]!].map((user_id) => ({
          family_id: family.id,
          user_id,
          role: "MEMBER" as const,
        })),
      });
    }
  });

  afterAll(async () => {
    // Guard the filters: Prisma drops an undefined one and would delete every row.
    if (familyIds.length > 0) {
      await prisma.family.deleteMany({ where: { id: { in: familyIds } } });
    }
    if (profileIds.length > 0) {
      await prisma.profile.deleteMany({ where: { id: { in: profileIds } } });
    }
    await prisma.$disconnect();
  });

  it("opens one DM per pair when both members open it at once", async () => {
    const pairs = Array.from(
      { length: PAIRS },
      (_, i) =>
        [familyIds[i]!, profileIds[2 * i]!, profileIds[2 * i + 1]!] as const
    );

    const results = await Promise.allSettled(
      pairs.flatMap(([familyId, a, b]) => [
        chat.findOrCreateDirect(familyId, a, b),
        chat.findOrCreateDirect(familyId, b, a),
      ])
    );

    expect(results.filter((r) => r.status === "rejected")).toEqual([]);
    expect(
      await prisma.conversation.count({
        where: { family_id: { in: familyIds } },
      })
    ).toBe(PAIRS);
    expect(
      await prisma.conversationMember.count({
        where: { conversation: { family_id: { in: familyIds } } },
      })
    ).toBe(PAIRS * 2);
  });
});
