/**
 * Demo and device-test data (W4-B2 #61, W5-B1 #64, demo video #68).
 *
 * Creates synthetic accounts, two families and one active location share so
 * the two-phone runbook (docs/testing/device-run-runbook.md) can start from a
 * known state. Every row it owns hangs off a Profile whose email ends in
 * DEMO_EMAIL_DOMAIN, so a re-run deletes exactly those rows and nothing else.
 *
 * Rows are written with Prisma in the same shape the use cases write them
 * (lowercased email, argon2id hash from the real hasher, OWNER/MEMBER rows,
 * share with last_seq equal to the newest sample's seq).
 */
import { randomBytes, randomUUID } from "node:crypto";
import { Prisma, type PrismaClient } from "@prisma/client";
import type { PasswordHasher } from "../src/modules/auth/application/password-hasher.js";

export const DEMO_EMAIL_DOMAIN = "demo.familyconnect.test";

/** Centre of "Demo Park", a fictional park. Synthetic, not anyone's address. */
export const DEMO_PARK = { lat: 10.7743, lon: 106.6922 } as const;

const SHARE_DURATION_MS = 2 * 60 * 60 * 1000;
const SAMPLE_INTERVAL_MS = 60 * 1000;

/** Small walk inside the park: offsets in degrees (~10 m per 0.0001). */
const SAMPLE_PATH = [
  { dLat: 0.0, dLon: 0.0, accuracyM: 25, batteryPct: 81 },
  { dLat: 0.0001, dLon: 0.00008, accuracyM: 18, batteryPct: 80 },
  { dLat: 0.0002, dLon: 0.00015, accuracyM: 12, batteryPct: 80 },
  { dLat: 0.00028, dLon: 0.0002, accuracyM: 9, batteryPct: 79 },
] as const;

const ACCOUNTS = [
  { key: "ownerA", local: "owner-a", displayName: "Owner A (demo)" },
  { key: "memberA", local: "member-a", displayName: "Member A (demo)" },
  { key: "memberA2", local: "member-a2", displayName: "Member A2 (demo)" },
  { key: "outsiderB", local: "outsider-b", displayName: "Outsider B (demo)" },
] as const;

type AccountKey = (typeof ACCOUNTS)[number]["key"];

/** Models that are seeded only once they exist in schema.prisma on main. */
const OPTIONAL_MODELS = ["Message", "ChatMessage", "Notification"] as const;

export class SeedRefusedError extends Error {}

/**
 * Throws unless SEED_DEMO=1 and DATABASE_URL does not look like production.
 * Staging and local databases are allowed.
 */
export function assertSeedAllowed(env: NodeJS.ProcessEnv): string {
  if (env.SEED_DEMO !== "1") {
    throw new SeedRefusedError(
      "Refusing to seed: set SEED_DEMO=1 to confirm this is a demo or test database."
    );
  }
  const url = env.DATABASE_URL;
  if (!url) {
    throw new SeedRefusedError("Refusing to seed: DATABASE_URL is not set.");
  }
  if (env.NODE_ENV === "production" || /prod/i.test(url)) {
    throw new SeedRefusedError(
      "Refusing to seed: NODE_ENV or DATABASE_URL looks like production."
    );
  }
  return url;
}

export interface SeededAccount {
  key: AccountKey;
  email: string;
  password: string;
  displayName: string;
  profileId: string;
}

export interface SeedResult {
  accounts: SeededAccount[];
  familyAId: string;
  familyBId: string;
  shareId: string;
  shareExpiresAt: Date;
  sampleCount: number;
  skipped: string[];
}

export interface SeedOptions {
  now?: Date;
}

export function demoEmail(local: string): string {
  return `${local}@${DEMO_EMAIL_DOMAIN}`;
}

function generatePassword(): string {
  // 18 random bytes -> 24 base64url characters.
  return randomBytes(18).toString("base64url");
}

/** Deletes every row owned by demo Profiles. Returns the number of Profiles removed. */
export async function resetDemoData(
  tx: Prisma.TransactionClient
): Promise<number> {
  const demoWhere = { email: { endsWith: `@${DEMO_EMAIL_DOMAIN}` } };
  const demoProfiles = await tx.profile.findMany({
    where: demoWhere,
    select: { id: true },
  });
  const demoIds = demoProfiles.map((p) => p.id);
  if (demoIds.length === 0) return 0;

  // Families are not owned by a Profile, so delete only those whose every
  // member is a demo Profile. A family with any real member is left alone.
  const touched = await tx.familyMember.findMany({
    where: { user_id: { in: demoIds } },
    select: { family_id: true },
  });
  const familyIds = [...new Set(touched.map((m) => m.family_id))];
  const withRealMembers = await tx.familyMember.findMany({
    where: { family_id: { in: familyIds }, user_id: { notIn: demoIds } },
    select: { family_id: true },
  });
  const keep = new Set(withRealMembers.map((m) => m.family_id));
  await tx.family.deleteMany({
    where: { id: { in: familyIds.filter((id) => !keep.has(id)) } },
  });

  // Sessions, tokens, memberships, invites, shares and samples cascade.
  const { count } = await tx.profile.deleteMany({ where: demoWhere });
  return count;
}

export async function seedDemo(
  prisma: PrismaClient,
  hasher: PasswordHasher,
  options: SeedOptions = {}
): Promise<SeedResult> {
  const now = options.now ?? new Date();

  const prepared = await Promise.all(
    ACCOUNTS.map(async (a) => {
      const password = generatePassword();
      return {
        ...a,
        email: demoEmail(a.local),
        password,
        passwordHash: await hasher.hash(password),
      };
    })
  );

  return prisma.$transaction(async (tx) => {
    await resetDemoData(tx);

    const accounts: SeededAccount[] = [];
    for (const a of prepared) {
      const profile = await tx.profile.create({
        data: {
          email: a.email,
          password_hash: a.passwordHash,
          display_name: a.displayName,
        },
      });
      accounts.push({
        key: a.key,
        email: a.email,
        password: a.password,
        displayName: a.displayName,
        profileId: profile.id,
      });
    }
    const id = (key: AccountKey) =>
      accounts.find((a) => a.key === key)!.profileId;

    const familyA = await tx.family.create({
      data: {
        name: "Demo Family A",
        family_members: {
          create: [
            { user_id: id("ownerA"), role: "OWNER" },
            { user_id: id("memberA"), role: "MEMBER" },
            { user_id: id("memberA2"), role: "MEMBER" },
          ],
        },
      },
    });
    const familyB = await tx.family.create({
      data: {
        name: "Demo Family B",
        family_members: {
          create: [{ user_id: id("outsiderB"), role: "OWNER" }],
        },
      },
    });

    const firstCapturedAt =
      now.getTime() - (SAMPLE_PATH.length - 1) * SAMPLE_INTERVAL_MS;
    const shareExpiresAt = new Date(now.getTime() + SHARE_DURATION_MS);
    const share = await tx.locationShare.create({
      data: {
        family_id: familyA.id,
        owner_user_id: id("ownerA"),
        state: "ACTIVE",
        visibility_mode: "FAMILY",
        command_id: `demo-seed-${randomUUID()}`,
        started_at: new Date(firstCapturedAt),
        expires_at: shareExpiresAt,
        last_seq: SAMPLE_PATH.length - 1,
        samples: {
          create: SAMPLE_PATH.map((p, seq) => ({
            client_sample_id: `demo-seed-sample-${seq}`,
            seq,
            lat: DEMO_PARK.lat + p.dLat,
            lon: DEMO_PARK.lon + p.dLon,
            accuracy_m: p.accuracyM,
            battery_pct: p.batteryPct,
            captured_at: new Date(firstCapturedAt + seq * SAMPLE_INTERVAL_MS),
            received_at: new Date(firstCapturedAt + seq * SAMPLE_INTERVAL_MS),
          })),
        },
      },
    });

    return {
      accounts,
      familyAId: familyA.id,
      familyBId: familyB.id,
      shareId: share.id,
      shareExpiresAt,
      sampleCount: SAMPLE_PATH.length,
      skipped: skippedOptionalModels(),
    };
  });
}

/**
 * Chat and notification tables are not on main yet. When one lands, add its
 * seeding to seedDemo; until then the report says it was skipped.
 */
export function skippedOptionalModels(
  present: readonly string[] = Object.values(Prisma.ModelName)
): string[] {
  const missing = OPTIONAL_MODELS.filter((m) => !present.includes(m));
  const notYetSeeded = OPTIONAL_MODELS.filter((m) => present.includes(m));
  return [
    ...(missing.length > 0
      ? [`chat messages and notifications: no ${missing.join("/")} model`]
      : []),
    ...notYetSeeded.map(
      (m) => `${m}: model exists but seed-demo does not fill it yet`
    ),
  ];
}

export function formatSeedReport(result: SeedResult): string {
  const rows = result.accounts.map((a) => [
    a.displayName,
    a.email,
    a.password,
    a.profileId,
  ]);
  const header = ["Account", "Email", "Password", "Profile id"];
  const widths = header.map((h, i) =>
    Math.max(h.length, ...rows.map((r) => r[i].length))
  );
  const line = (cells: string[]) =>
    `| ${cells.map((c, i) => c.padEnd(widths[i])).join(" | ")} |`;
  return [
    line(header),
    `| ${widths.map((w) => "-".repeat(w)).join(" | ")} |`,
    ...rows.map(line),
    "",
    `Family A (Owner A, Member A, Member A2): ${result.familyAId}`,
    `Family B (Outsider B):                   ${result.familyBId}`,
    `Owner A active share (FAMILY):           ${result.shareId}`,
    `  ${result.sampleCount} samples around Demo Park, expires ${result.shareExpiresAt.toISOString()}`,
    ...result.skipped.map((s) => `Skipped: ${s}`),
    "",
    "Passwords are shown only now. Re-run to reset them.",
  ].join("\n");
}
