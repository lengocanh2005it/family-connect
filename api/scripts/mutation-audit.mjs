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
 * After a run, `git diff` must be clean for the mutated sources.
 */
import { spawnSync } from "node:child_process";
import { readFileSync, writeFileSync } from "node:fs";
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

        const { mediaPaths, activeMemberIds } =`,
    replacement: `        const { mediaPaths, activeMemberIds } =`,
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
      "member leave revokes",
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
    name: "actor-scope (share commandId owner check)",
    file: "src/modules/location/application/start-share.use-case.ts",
    find: `      if (existing.ownerUserId !== cmd.callerId) {`,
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
];

let survived = 0;
for (const mutation of mutations) {
  const path = join(apiRoot, mutation.file);
  const original = readFileSync(path, "utf8");
  const occurrences = original.split(mutation.find).length - 1;
  const expected = mutation.occurrence === "first" ? 1 : 1;
  if (occurrences < 1 || (mutation.occurrence !== "first" && occurrences !== expected)) {
    console.error(`SKIP ${mutation.name}: anchor found ${occurrences} time(s)`);
    survived++;
    continue;
  }
  const mutated =
    mutation.occurrence === "first"
      ? original.replace(mutation.find, mutation.replacement)
      : original.replace(mutation.find, mutation.replacement);
  let status;
  try {
    writeFileSync(path, mutated);
    const result = spawnSync("bun", mutation.args, {
      cwd: apiRoot,
      shell: true,
      stdio: "inherit",
      env: process.env,
    });
    status = result.status;
  } finally {
    writeFileSync(path, original);
  }
  const restored = readFileSync(path, "utf8") === original;
  const killed = status !== 0;
  console.log(
    `${killed ? "KILLED" : "SURVIVED"} ${mutation.name} (restored=${restored})`
  );
  if (!killed || !restored) survived++;
}

if (survived > 0) {
  console.error(`Mutation audit FAILED: ${survived} mutation(s) survived or unrestored.`);
  process.exit(1);
}
console.log("Mutation audit passed: every mutation was killed and sources restored.");
