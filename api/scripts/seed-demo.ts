/**
 * Usage (from api/): SEED_DEMO=1 DATABASE_URL=... bun run seed:demo
 * See docs/testing/demo-seed.md.
 */
import { PrismaService } from "../src/infrastructure/prisma/prisma.service.js";
import { Argon2PasswordHasher } from "../src/modules/auth/infrastructure/argon2-password-hasher.js";
import {
  assertSeedAllowed,
  formatSeedReport,
  seedDemo,
  SeedRefusedError,
} from "./demo-seed.js";

async function main(): Promise<void> {
  assertSeedAllowed(process.env);
  const prisma = new PrismaService();
  try {
    const result = await seedDemo(prisma, new Argon2PasswordHasher());
    console.log(formatSeedReport(result));
  } finally {
    await prisma.$disconnect();
  }
}

main().catch((err: unknown) => {
  console.error(err instanceof SeedRefusedError ? err.message : err);
  process.exit(1);
});
