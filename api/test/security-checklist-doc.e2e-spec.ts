/**
 * Keeps docs/testing/security-checklist.md in step with Section 12.2 of the
 * test plan: one row per checklist line, in order, naming tests that exist.
 * It starts no app, but it runs with the e2e suites (and their database reset)
 * because most rows point at them.
 */
import { existsSync, readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";

const repo = fileURLToPath(new URL("../../", import.meta.url));
const read = (path: string) => readFileSync(`${repo}${path}`, "utf8");

/** Paths in the table are under `api/` unless they start at the repo root. */
const repoPath = (path: string) =>
  /^(app|docs|\.github)\//.test(path) ? path : `api/${path}`;

/** The bullets of Section 12.2, in order, keyed `SEC-01`, `SEC-02`, … */
function checklistLines(): Map<string, string> {
  const plan = read("docs/srs/12-test-plan.md");
  const section = plan.split(/^## 12\.2\..*$/m)[1]?.split(/^## /m)[0] ?? "";
  const bullets = section
    .split("\n")
    .filter((line) => line.startsWith("- "))
    .map((line) => line.slice(2).trim());
  return new Map(
    bullets.map((text, i) => [`SEC-${String(i + 1).padStart(2, "0")}`, text])
  );
}

interface Row {
  cells: number;
  line: string;
  tests: string;
  status: string;
}

function tableRows(): Map<string, Row> {
  const rows = read("docs/testing/security-checklist.md")
    .split("\n")
    .filter((line) => /^\| SEC-\d+ \|/.test(line))
    .map((line) => line.replace(/^\| | \|$/g, "").split(" | "));
  return new Map(
    rows.map((cells) => {
      const [id, line, tests, status] = cells;
      return [id, { cells: cells.length, line, tests, status }];
    })
  );
}

/**
 * `file › name › name; › name` items of a Tests cell. An item without a file
 * continues the previous file. A trailing `(…)` explains the test and is not
 * part of its name; `all` means every test in the file.
 */
function namedTests(tests: string): { path: string; name: string }[] {
  let path: string | undefined;
  return tests.split("; ").flatMap((item) => {
    const [head, ...names] = item.split(/\s*› /);
    const file = /`([^`\s]+\/[^`\s]+\.\w+)`/.exec(head)?.[1];
    if (file) path = file;
    else if (head.trim() !== "") path = undefined;
    if (!path) return [];
    const from = path;
    return names
      .map((name) => name.replace(/ \([^)]*\)$/, "").trim())
      .filter((name) => name !== "all")
      .map((name) => ({ path: from, name }));
  });
}

/**
 * A test, `describe` or Kotlin `@Test fun` title, not any matching text. A
 * title may end in its own `(…)`, such as `(T13)` or `(%j)`.
 */
const declares = (source: string, name: string) =>
  [`"${name}"`, `"${name} (`, `fun ${name}(`].some((title) =>
    source.includes(title)
  );

const firstWords = (text: string) => text.split(/\s+/).slice(0, 6).join(" ");

describe("Security checklist map (docs/testing/security-checklist.md)", () => {
  const lines = checklistLines();
  const rows = tableRows();

  it("reads the Section 12.2 checklist", () => {
    expect(lines.size).toBeGreaterThan(10);
  });

  it("has one row per Section 12.2 line, in order, and no extra rows", () => {
    expect([...rows.keys()]).toEqual([...lines.keys()]);
  });

  it("starts each row with the first words of its line", () => {
    const mismatched = [...lines]
      .filter(([id, text]) => !rows.get(id)?.line.startsWith(firstWords(text)))
      .map(([id, text]) => `${id}: expected "${firstWords(text)} …"`);
    expect(mismatched).toEqual([]);
  });

  it("splits every row into exactly four cells", () => {
    // A " | " inside a cell would shift the columns.
    const malformed = [...rows]
      .filter(([, { cells }]) => cells !== 4)
      .map(([id]) => id);
    expect(malformed).toEqual([]);
  });

  it("gives every row a known status", () => {
    const unknown = [...rows]
      .filter(
        ([, { status }]) => !/^(covered|added|partial|pending)\b/.test(status)
      )
      .map(([id]) => id);
    expect(unknown).toEqual([]);
  });

  it("names only files that exist", () => {
    const paths = [...rows.values()].flatMap(({ tests }) =>
      [...tests.matchAll(/`([^`\s]+\/[^`\s]+\.\w+)`/g)].map(([, path]) =>
        repoPath(path)
      )
    );
    expect(paths.length).toBeGreaterThan(0);
    expect(paths.filter((path) => !existsSync(`${repo}${path}`))).toEqual([]);
  });

  it("names only tests that exist in their file", () => {
    const tests = [...rows.values()].flatMap(({ tests }) => namedTests(tests));
    expect(tests.length).toBeGreaterThan(80);
    const missing = tests
      .filter(({ path, name }) => !declares(read(repoPath(path)), name))
      .map(({ path, name }) => `${path} › ${name}`);
    expect(missing).toEqual([]);
  });
});
