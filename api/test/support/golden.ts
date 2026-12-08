import {
  existsSync,
  mkdirSync,
  readdirSync,
  readFileSync,
  writeFileSync,
} from "node:fs";
import { join } from "node:path";
import { fileURLToPath } from "node:url";

/**
 * Golden responses shared with the Android app (#158, SEC-14). The app's unit
 * test `GoldenContractTest` decodes every file here with its production DTOs,
 * so a renamed or retyped field fails CI on both sides.
 */
export const GOLDEN_DIR = fileURLToPath(
  new URL("../../../contracts/golden/", import.meta.url)
);

/** `UPDATE_GOLDEN=1 bun run test:e2e -- golden` rewrites the files. */
export const updatingGolden = process.env.UPDATE_GOLDEN === "1";

/** Every volatile timestamp becomes this value. */
export const GOLDEN_TIME = "2026-01-01T00:00:00.000Z";

const UUID = /[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}/gi;
const ISO_TIME = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d+)?Z$/;
/** Opaque strings: replaced by `<key>` so the JSON type stays a string. */
const OPAQUE_KEYS = new Set([
  "accessToken",
  "refreshToken",
  "token",
  "nextCursor",
]);
/** Byte counts that depend on the image encoder build, not on the contract. */
const SIZE_KEYS = new Set(["sizeBytes"]);
export const GOLDEN_SIZE = 1024;

/**
 * Replaces volatile values so the same scenario always produces the same
 * JSON. Each distinct UUID becomes a placeholder UUID numbered by first
 * appearance, ISO timestamps become `GOLDEN_TIME`, tokens and cursors become
 * `<name>`, and encoder-dependent byte sizes become `GOLDEN_SIZE`. Every
 * placeholder keeps the JSON type of the value it replaces, so the Android
 * DTOs see the same types the API sends. `null` stays `null`.
 */
export function normalize(body: unknown): unknown {
  const ids = new Map<string, string>();
  const placeholder = (id: string) => {
    const key = id.toLowerCase();
    if (!ids.has(key)) {
      const n = String(ids.size + 1).padStart(12, "0");
      ids.set(key, `00000000-0000-4000-8000-${n}`);
    }
    return ids.get(key) as string;
  };

  const walk = (value: unknown, key?: string): unknown => {
    if (Array.isArray(value)) return value.map((item) => walk(item));
    if (value !== null && typeof value === "object") {
      return Object.fromEntries(
        Object.entries(value).map(([k, v]) => [k, walk(v, k)])
      );
    }
    if (key && SIZE_KEYS.has(key) && typeof value === "number") {
      return GOLDEN_SIZE;
    }
    if (typeof value !== "string") return value;
    if (key && OPAQUE_KEYS.has(key)) return `<${key}>`;
    if (ISO_TIME.test(value)) return GOLDEN_TIME;
    return value.replace(UUID, placeholder);
  };
  return walk(body);
}

/** Names checked during this run, to find golden files no test produces. */
const checked = new Set<string>();

/**
 * Compares a normalized response body with `contracts/golden/<name>.json`, or
 * writes the file when `UPDATE_GOLDEN=1`.
 */
export function expectGolden(name: string, body: unknown): void {
  checked.add(name);
  const file = join(GOLDEN_DIR, `${name}.json`);
  const actual = normalize(body);
  if (updatingGolden) {
    mkdirSync(GOLDEN_DIR, { recursive: true });
    writeFileSync(file, `${JSON.stringify(actual, null, 2)}\n`);
    return;
  }
  if (!existsSync(file)) {
    throw new Error(
      `Missing golden file ${name}.json. Run UPDATE_GOLDEN=1 bun run test:e2e -- golden`
    );
  }
  expect(actual).toEqual(JSON.parse(readFileSync(file, "utf8")));
}

/** Golden files on disk that no test checked in this run. */
export function uncheckedGoldenFiles(): string[] {
  if (!existsSync(GOLDEN_DIR)) return [];
  return readdirSync(GOLDEN_DIR)
    .filter((file) => file.endsWith(".json"))
    .map((file) => file.slice(0, -".json".length))
    .filter((name) => !checked.has(name));
}
