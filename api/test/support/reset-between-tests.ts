import { connectTestDatabase, resetDatabase } from "./database.js";

// Loaded through `setupFilesAfterEnv`, so every e2e test starts from an empty
// database. Suites share one PostgreSQL database, which is why the e2e config
// runs them one at a time (`maxWorkers: 1`).
const prisma = connectTestDatabase();

beforeEach(async () => {
  await resetDatabase(prisma);
});

afterAll(async () => {
  await prisma.$disconnect();
});
