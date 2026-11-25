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
