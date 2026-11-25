import { PrismaService } from "../src/infrastructure/prisma/prisma.service.js";
import { PrismaTransactionRunner } from "../src/infrastructure/prisma/prisma-transaction.runner.js";

describe("PostgreSQL transaction runner", () => {
  const prisma = new PrismaService();
  const runner = new PrismaTransactionRunner(prisma);
  const email = `tx-${crypto.randomUUID()}@example.test`;
  const hashField = "password_hash";

  beforeAll(async () => {
    await prisma.$connect();
  });
  afterAll(async () => {
    await prisma.profile.deleteMany({ where: { email } });
    await prisma.profile.deleteMany({ where: { email: `${email}-rollback` } });
    await prisma.$disconnect();
  });

  it("has the five v0 tables after migrations", async () => {
    const rows = await prisma.$queryRaw<{ table_name: string }[]>`
      SELECT table_name FROM information_schema.tables
      WHERE table_schema = 'public' AND table_name IN
        ('profiles', 'refresh_tokens', 'families', 'family_members', 'family_invites')`;
    expect(rows.map((row) => row.table_name).sort()).toEqual([
      "families",
      "family_invites",
      "family_members",
      "profiles",
      "refresh_tokens",
    ]);
  });

  it("commits successful work and rolls back thrown work", async () => {
    await runner.run(async (tx) =>
      (tx as typeof prisma).profile.create({
        data: { email, [hashField]: "hash", display_name: "test" },
      })
    );
    expect(await prisma.profile.count({ where: { email } })).toBe(1);
    await expect(
      runner.run(async (tx) => {
        await (tx as typeof prisma).profile.create({
          data: {
            email: `${email}-rollback`,
            [hashField]: "hash",
            display_name: "test",
          },
        });
        throw new Error("rollback");
      })
    ).rejects.toThrow("rollback");
    expect(
      await prisma.profile.count({ where: { email: `${email}-rollback` } })
    ).toBe(0);
  });
});
