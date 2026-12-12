/**
 * Issue #30 mutation audit (no third-party dependency).
 *
 * For each security-critical check: apply one temporary mutation, run the
 * smallest relevant test, expect it to FAIL (mutation killed), then restore
 * the file byte-for-byte. Exits non-zero if any mutation survives.
 *
 * Usage (from api/):
 *   $env:DATABASE_URL = "postgresql://family:family@localhost:5432/familyconnect"
 *   node scripts/mutation-audit.mjs
 *
 * Without a database, run only the unit-test mutations:
 *   $env:MUTATION_FILTER = "family-access"
 *   node scripts/mutation-audit.mjs
 *
 * Every mutated source is restored byte-for-byte, including existing edits.
 */
import { spawnSync } from "node:child_process";
import {
  mkdtempSync,
  readFileSync,
  rmdirSync,
  rmSync,
  writeFileSync,
} from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const apiRoot = join(dirname(fileURLToPath(import.meta.url)), "..");

const mutations = [
  {
    name: "owner-authorization (dissolve role check)",
    file: "src/modules/family/application/family-lifecycle.use-cases.ts",
    find: `        if (membership.role !== "OWNER") {
          throw new ForbiddenError("Family Owner required");
        }

        await this.lifecycle.insertCommand(tx, {`,
    replacement: `        await this.lifecycle.insertCommand(tx, {`,
    args: [
      "run",
      "test:e2e",
      "--",
      "test/family-lifecycle.e2e-spec.ts",
      "-t",
      "member dissolve is forbidden",
    ],
  },
  {
    name: "active-membership (leave inactive-target check, first occurrence)",
    file: "src/modules/family/application/family-lifecycle.use-cases.ts",
    find: `        if (!membership || membership.status !== "ACTIVE") throw notFound();`,
    replacement: `        if (!membership) throw notFound();`,
    occurrence: "first",
    args: [
      "run",
      "test:e2e",
      "--",
      "test/family-lifecycle.e2e-spec.ts",
      "-t",
      "concurrent leaves and transfer-vs-dissolve",
    ],
  },
  {
    name: "revocation (leave revocation port call)",
    file: "src/modules/family/application/family-lifecycle.use-cases.ts",
    find: `        await this.revocation.revoke(tx, familyId, profileId, at);`,
    replacement: `        void 0;`,
    args: [
      "run",
      "test:e2e",
      "--",
      "test/family-lifecycle.e2e-spec.ts",
      "-t",
      "member leave revokes",
    ],
  },
  {
    name: "outsider protection (all lifecycle actions)",
    file: "src/modules/family/application/family-lifecycle.use-cases.ts",
    find: `if (!membership || membership.status !== "ACTIVE") throw notFound();`,
    replacement: `if (!membership || membership.status !== "ACTIVE") return;`,
    all: true,
    args: [
      "run",
      "test:e2e",
      "--",
      "test/family-lifecycle.e2e-spec.ts",
      "-t",
      "outsider gets the protected",
    ],
  },
  {
    name: "selected-recipient removal",
    file: "src/modules/family/infrastructure/membership-revocation.coordinator.ts",
    find: `await this.location.removeMemberFromRecipients(tx, familyId, profileId);`,
    replacement: `void 0;`,
    args: [
      "run",
      "test:e2e",
      "--",
      "test/family-lifecycle.e2e-spec.ts",
      "-t",
      "member leave revokes",
    ],
  },
  {
    name: "conversation revocation",
    file: "src/modules/family/infrastructure/membership-revocation.coordinator.ts",
    find: `await this.chat.markLeftForFamily(tx, familyId, profileId, at);`,
    replacement: `void 0;`,
    args: [
      "run",
      "test:e2e",
      "--",
      "test/family-lifecycle.e2e-spec.ts",
      "-t",
      "group chat access stops immediately",
    ],
  },
  {
    name: "group reactivation after rejoin",
    file: "src/modules/family/infrastructure/membership-revocation.coordinator.ts",
    find: `await this.chat.restoreGroupMembership(tx, familyId, profileId);`,
    replacement: `void 0;`,
    args: [
      "run",
      "test:e2e",
      "--",
      "test/family-lifecycle.e2e-spec.ts",
      "-t",
      "group chat access stops immediately",
    ],
  },
  {
    name: "realtime Family eviction",
    file: "src/modules/realtime/application/realtime-hub.ts",
    find: `this.leaveFamily(socket, familyId);`,
    replacement: `void socket; void familyId;`,
    args: [
      "run",
      "test",
      "--",
      "src/modules/realtime/application/realtime-hub.spec.ts",
      "-t",
      "evicts only the target Family",
    ],
  },
  {
    name: "actor-scope (share commandId owner check)",
    file: "src/modules/location/application/start-share.use-case.ts",
    find: `    if (share.ownerUserId !== cmd.callerId) {`,
    replacement: `      if (false) {`,
    occurrence: "first",
    args: [
      "run",
      "test",
      "--",
      "src/modules/location/application/start-share.use-case.spec.ts",
      "-t",
      "belongs to a different user",
    ],
  },
  {
    name: "family-access (active-membership check in transaction)",
    file: "src/modules/family/application/family-access.policy.ts",
    find: `      if (role === null) throw new NotFoundError("Not found");`,
    replacement: `      void role;`,
    args: [
      "run",
      "test",
      "--",
      "src/modules/family/application/family-access.policy.spec.ts",
      "-t",
      "rejects the whole operation when any requested Profile is inactive",
    ],
  },
  {
    name: "family-access (scoped query must be non-null)",
    file: "src/modules/family/application/family-access.policy.ts",
    find: `    if (resource === null) throw new NotFoundError("Not found");`,
    replacement: `    if (resource === undefined) throw new NotFoundError("Not found");`,
    args: [
      "run",
      "test",
      "--",
      "src/modules/family/application/family-access.policy.spec.ts",
      "-t",
      "answers 404 when the scoped query finds nothing",
    ],
  },
  {
    name: "realtime (per-delivery membership re-check)",
    file: "src/modules/realtime/application/realtime-hub.ts",
    find: `      mayRead: (profileId) => this.access.canReadFamily(profileId, familyId),`,
    replacement: `      mayRead: async () => true,`,
    args: [
      "run",
      "test",
      "--",
      "src/modules/realtime/application/realtime-hub.spec.ts",
      "-t",
      "stops a family's hints, and leaves its rooms, once the membership ends",
    ],
  },
  {
    name: "336 realtime eviction (e2e, socket stays out of rooms after rejoin)",
    file: "src/modules/realtime/application/realtime-hub.ts",
    find: `  async evictFromFamily(userId: string, familyId: string): Promise<void> {`,
    replacement: `  async evictFromFamily(userId: string, familyId: string): Promise<void> {
    return;`,
    args: [
      "run",
      "test:e2e",
      "--",
      "test/realtime.e2e-spec.ts",
      "-t",
      "evicts the removed member",
    ],
  },
  {
    name: "336 share revocation (e2e, old share_id stopped on member removal)",
    file: "src/modules/location/infrastructure/prisma-location-share.repository.ts",
    find: `    revokedAt: Date
  ): Promise<void> {
    await asTx(tx, this.prisma).locationShare.updateMany({`,
    replacement: `    revokedAt: Date
  ): Promise<void> {
    return;
    await asTx(tx, this.prisma).locationShare.updateMany({`,
    args: [
      "run",
      "test:e2e",
      "--",
      "test/location-sharing.e2e-spec.ts",
      "-t",
      "stops the old share",
    ],
  },
  {
    name: "343 seq guard (e2e, sample ordering on PostgreSQL)",
    file: "src/modules/location/infrastructure/prisma-location-share.repository.ts",
    find: `        if (data.seq <= share.last_seq) return null;`,
    replacement: `        // seq guard removed by mutation (#343)`,
    args: [
      "run",
      "test:e2e",
      "--",
      "test/location-sharing.e2e-spec.ts",
      "-t",
      "ignores seq 8|keeps seq 10",
    ],
  },
  {
    name: "343 freshness boundary (unit, 2-minute edge)",
    file: "src/modules/location/domain/location-freshness.ts",
    find: `    ageMs <= FRESHNESS_WINDOW_MS`,
    replacement: `    ageMs < FRESHNESS_WINDOW_MS`,
    args: [
      "run",
      "test",
      "--",
      "src/modules/location/domain/location-freshness.spec.ts",
      "-t",
      "exactly 2 minutes ago",
    ],
  },
];

const reports = mkdtempSync(join(tmpdir(), "issue30-mutation-"));
const reportPath = join(reports, "results.json");

function runTest(mutation) {
  const [, script, , file, , pattern] = mutation.args;
  rmSync(reportPath, { force: true });
  const result = spawnSync(
    process.execPath,
    [
      "--experimental-vm-modules",
      join(apiRoot, "node_modules/jest/bin/jest.js"),
      ...(script === "test:e2e" ? ["--config", "test/jest-e2e.json"] : []),
      file,
      "-t",
      pattern,
      "--runInBand",
      "--json",
      "--outputFile",
      reportPath,
    ],
    { cwd: apiRoot, encoding: "utf8", timeout: 120_000, env: process.env }
  );
  if (result.error || result.signal)
    throw result.error ?? new Error(result.signal);
  const report = JSON.parse(readFileSync(reportPath, "utf8"));
  const assertions = report.testResults.flatMap(
    (test) => test.assertionResults
  );
  if (
    !assertions.length ||
    report.testResults.some((test) => test.testExecError)
  ) {
    throw new Error(`Test did not reach assertions: ${result.stderr}`);
  }
  return {
    status: result.status,
    passed: report.numPassedTests,
    failed: report.numFailedTests,
  };
}

let survived = 0;
// Optional substring filter, e.g. MUTATION_FILTER=family-access to run the
// DB-free unit mutations without a PostgreSQL instance.
const filter = process.env.MUTATION_FILTER;
try {
  for (const mutation of mutations) {
    if (filter && !mutation.name.includes(filter)) continue;
    const path = join(apiRoot, mutation.file);
    const original = readFileSync(path, "utf8");
    const normalized = original.replaceAll("\r\n", "\n");
    const occurrences = normalized.split(mutation.find).length - 1;
    if (
      occurrences < 1 ||
      (!mutation.all && mutation.occurrence !== "first" && occurrences !== 1)
    ) {
      console.error(
        `SKIP ${mutation.name}: anchor found ${occurrences} time(s)`
      );
      survived++;
      continue;
    }
    const baseline = runTest(mutation);
    if (baseline.status !== 0 || baseline.passed < 1 || baseline.failed !== 0) {
      throw new Error(`Baseline failed: ${mutation.name}`);
    }
    const mutated = mutation.all
      ? normalized.replaceAll(mutation.find, mutation.replacement)
      : normalized.replace(mutation.find, mutation.replacement);
    let killed;
    try {
      writeFileSync(path, mutated);
      const result = runTest(mutation);
      killed = result.status === 1 && result.failed > 0;
    } finally {
      writeFileSync(path, original);
    }
    const restored = readFileSync(path, "utf8") === original;
    console.log(
      `${killed ? "KILLED" : "SURVIVED"} ${mutation.name} (restored=${restored})`
    );
    if (!killed || !restored) survived++;
  }
} finally {
  rmSync(reportPath, { force: true });
  rmdirSync(reports);
}

if (survived > 0) {
  console.error(
    `Mutation audit FAILED: ${survived} mutation(s) survived or unrestored.`
  );
  process.exit(1);
}
console.log(
  "Mutation audit passed: every mutation was killed and sources restored."
);
