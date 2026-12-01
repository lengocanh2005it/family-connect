import type { PrismaClient } from "@prisma/client";
import { Argon2PasswordHasher } from "../../src/modules/auth/infrastructure/argon2-password-hasher.js";

/** The password of every user made by `createUser`. */
export const TEST_PASSWORD = "e2e correct horse battery staple";

export interface TestUser {
  id: string;
  email: string;
  password: string;
  displayName: string;
}

export interface TestFamily {
  id: string;
  name: string;
}

// Hashing with argon2 is slow on purpose, so all test users share one hash.
let passwordHash: Promise<string> | undefined;

/** Inserts a Profile that can log in with `TEST_PASSWORD`. */
export async function createUser(
  prisma: PrismaClient,
  { displayName = "E2E user" }: { displayName?: string } = {}
): Promise<TestUser> {
  passwordHash ??= new Argon2PasswordHasher().hash(TEST_PASSWORD);
  const id = crypto.randomUUID();
  const email = `${id}@example.test`;
  await prisma.profile.create({
    data: {
      id,
      email,
      password_hash: await passwordHash,
      display_name: displayName,
    },
  });
  return { id, email, password: TEST_PASSWORD, displayName };
}

/** Inserts a Family with an active Owner and, optionally, active Members. */
export async function createFamily(
  prisma: PrismaClient,
  {
    owner,
    members = [],
    name = "E2E family",
  }: { owner: TestUser; members?: TestUser[]; name?: string }
): Promise<TestFamily> {
  const id = crypto.randomUUID();
  await prisma.family.create({
    data: {
      id,
      name,
      family_members: {
        create: [
          { user_id: owner.id, role: "OWNER" },
          ...members.map((member) => ({
            user_id: member.id,
            role: "MEMBER" as const,
          })),
        ],
      },
    },
  });
  return { id, name };
}
