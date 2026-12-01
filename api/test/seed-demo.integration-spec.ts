import { PrismaService } from "../src/infrastructure/prisma/prisma.service.js";
import { Argon2PasswordHasher } from "../src/modules/auth/infrastructure/argon2-password-hasher.js";
import {
  assertSeedAllowed,
  DEMO_EMAIL_DOMAIN,
  formatSeedReport,
  seedDemo,
  SeedRefusedError,
  skippedOptionalModels,
} from "../scripts/demo-seed.js";

describe("seed-demo guard", () => {
  const url = "postgresql://family:family@localhost:5432/familyconnect";

  it("refuses without SEED_DEMO=1", () => {
    expect(() => assertSeedAllowed({ DATABASE_URL: url })).toThrow(
      SeedRefusedError
    );
    expect(() =>
      assertSeedAllowed({ SEED_DEMO: "true", DATABASE_URL: url })
    ).toThrow(SeedRefusedError);
  });

  it("refuses without DATABASE_URL", () => {
    expect(() => assertSeedAllowed({ SEED_DEMO: "1" })).toThrow(
      SeedRefusedError
    );
  });

  it("refuses a production-looking database or NODE_ENV", () => {
    for (const prodUrl of [
      "postgresql://u:p@db.prod.example:5432/app",
      "postgresql://u:p@localhost:5432/familyconnect_production",
    ]) {
      expect(() =>
        assertSeedAllowed({ SEED_DEMO: "1", DATABASE_URL: prodUrl })
      ).toThrow(SeedRefusedError);
    }
    expect(() =>
      assertSeedAllowed({
        SEED_DEMO: "1",
        DATABASE_URL: url,
        NODE_ENV: "production",
      })
    ).toThrow(SeedRefusedError);
  });

  it("allows a local or staging database with SEED_DEMO=1", () => {
    expect(assertSeedAllowed({ SEED_DEMO: "1", DATABASE_URL: url })).toBe(url);
  });

  it("reports chat and notification seeding as skipped", () => {
    expect(skippedOptionalModels(["Profile"])).toEqual([
      "chat messages and notifications: no Message/Notification model",
    ]);
    // The real schema has both models now, so no "no ... model" line.
    expect(skippedOptionalModels()).toEqual([
      "Message: model exists but seed-demo does not fill it yet",
      "Notification: model exists but seed-demo does not fill it yet",
    ]);
  });
});

describe("seed-demo on PostgreSQL", () => {
  const prisma = new PrismaService();
  const hasher = new Argon2PasswordHasher();
  const realEmail = `real-${crypto.randomUUID()}@example.test`;
  const demoWhere = { email: { endsWith: `@${DEMO_EMAIL_DOMAIN}` } };
  let realProfileId: string;
  let mixedFamilyId: string;

  beforeAll(async () => {
    await prisma.$connect();
    const real = await prisma.profile.create({
      data: { email: realEmail, password_hash: "x", display_name: "Real" },
    });
    realProfileId = real.id;
  });

  afterAll(async () => {
    // Set only by one test. Prisma drops an undefined filter, so an
    // unguarded deleteMany would delete every family.
    if (mixedFamilyId) {
      await prisma.family.deleteMany({ where: { id: mixedFamilyId } });
    }
    await prisma.profile.deleteMany({ where: { email: realEmail } });
    await prisma.profile.deleteMany({ where: demoWhere });
    await prisma.$disconnect();
  });

  it("creates the demo data with passwords that verify", async () => {
    const result = await seedDemo(prisma, hasher);

    expect(result.accounts).toHaveLength(4);
    for (const account of result.accounts) {
      expect(account.password.length).toBeGreaterThanOrEqual(15);
      expect(account.email.endsWith(`@${DEMO_EMAIL_DOMAIN}`)).toBe(true);
    }
    const owner = result.accounts.find((a) => a.key === "ownerA")!;
    const stored = await prisma.profile.findUniqueOrThrow({
      where: { id: owner.profileId },
    });
    expect(await hasher.verify(owner.password, stored.password_hash)).toBe(
      true
    );

    const familyA = await prisma.familyMember.findMany({
      where: { family_id: result.familyAId },
    });
    expect(familyA.map((m) => m.role).sort()).toEqual([
      "MEMBER",
      "MEMBER",
      "OWNER",
    ]);
    const outsider = result.accounts.find((a) => a.key === "outsiderB")!;
    expect(
      await prisma.familyMember.findMany({
        where: { family_id: result.familyBId },
        select: { user_id: true, role: true },
      })
    ).toEqual([{ user_id: outsider.profileId, role: "OWNER" }]);

    const share = await prisma.locationShare.findUniqueOrThrow({
      where: { id: result.shareId },
      include: { samples: true },
    });
    expect(share.state).toBe("ACTIVE");
    expect(share.expires_at.getTime()).toBeGreaterThan(Date.now());
    expect(share.samples).toHaveLength(result.sampleCount);
    expect(share.last_seq).toBe(result.sampleCount - 1);

    expect(formatSeedReport(result)).toContain(owner.password);
  });

  it("is idempotent and touches only its own rows", async () => {
    const first = await seedDemo(prisma, hasher);
    // A demo account in a family with a real member: the family must survive.
    const mixed = await prisma.family.create({
      data: {
        name: "Real family",
        family_members: {
          create: [
            { user_id: realProfileId, role: "OWNER" },
            { user_id: first.accounts[1].profileId, role: "MEMBER" },
          ],
        },
      },
    });
    mixedFamilyId = mixed.id;

    const second = await seedDemo(prisma, hasher);

    expect(await prisma.profile.count({ where: demoWhere })).toBe(4);
    expect(
      await prisma.family.count({
        where: { id: { in: [first.familyAId, first.familyBId] } },
      })
    ).toBe(0);
    expect(
      await prisma.locationShare.count({ where: { id: first.shareId } })
    ).toBe(0);
    expect(second.familyAId).not.toBe(first.familyAId);
    expect(second.accounts[0].password).not.toBe(first.accounts[0].password);

    expect(await prisma.profile.count({ where: { email: realEmail } })).toBe(1);
    expect(
      await prisma.familyMember.findMany({
        where: { family_id: mixed.id },
        select: { user_id: true },
      })
    ).toEqual([{ user_id: realProfileId }]);
  });
});
