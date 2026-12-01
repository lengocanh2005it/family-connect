/**
 * Keeps docs/testing/security-checklist.md in step with Section 12.2 of the
 * test plan: one row per checklist line, in order, naming test files that
 * exist. No app or database needed; it lives with the e2e suites because they
 * are the ones the table points at.
 */
import { existsSync, readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";

const repo = fileURLToPath(new URL("../../", import.meta.url));
const read = (path: string) => readFileSync(`${repo}${path}`, "utf8");

/** The bullets of Section 12.2, in order, as `SEC-01`, `SEC-02`, … */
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
  line: string;
  tests: string;
  status: string;
}

function tableRows(): Map<string, Row> {
  const doc = read("docs/testing/security-checklist.md");
  const rows = doc
    .split("\n")
    .filter((line) => /^\| SEC-\d+ \|/.test(line))
    .map((line) => line.split("|").map((cell) => cell.trim()));
  return new Map(
    rows.map(([, id, line, tests, status]) => [id, { line, tests, status }])
  );
}

const firstWords = (text: string) => text.split(/\s+/).slice(0, 6).join(" ");

describe("Security checklist map (docs/testing/security-checklist.md)", () => {
  const lines = checklistLines();
  const rows = tableRows();

  it("reads the Section 12.2 checklist", () => {
    expect(lines.size).toBeGreaterThan(10);
  });

  it("has one row per Section 12.2 line, and no extra rows", () => {
    expect([...rows.keys()]).toEqual([...lines.keys()]);
  });

  it("starts each row with the first words of its line", () => {
    const mismatched = [...lines]
      .filter(([id, text]) => !rows.get(id)?.line.startsWith(firstWords(text)))
      .map(([id, text]) => `${id}: expected "${firstWords(text)} …"`);
    expect(mismatched).toEqual([]);
  });

  it("gives every row a known status", () => {
    const unknown = [...rows]
      .filter(
        ([, { status }]) => !/^(covered|added|partial|pending)/.test(status)
      )
      .map(([id]) => id);
    expect(unknown).toEqual([]);
  });

  it("names only test files that exist", () => {
    const named = [...rows.values()].flatMap(({ tests }) =>
      [...tests.matchAll(/`((?:src|test|scripts|\.github)\/[^`]+)`/g)].map(
        ([, path]) => (path.startsWith(".github/") ? path : `api/${path}`)
      )
    );
    expect(named.length).toBeGreaterThan(0);
    expect(named.filter((path) => !existsSync(`${repo}${path}`))).toEqual([]);
  });

  it("has release:check run every e2e suite the table names", () => {
    const script = read("api/scripts/release-check.sh");
    const list = /^security_suites=\(([^)]*)\)/m.exec(script)?.[1] ?? "";
    const run = new Set(list.split(/\s+/).filter(Boolean));
    const named = new Set(
      [...rows.values()].flatMap(({ tests }) =>
        [...tests.matchAll(/`test\/([\w-]+)\.e2e-spec\.ts`/g)].map(
          ([, name]) => name
        )
      )
    );
    expect(named.size).toBeGreaterThan(0);
    expect([...named].filter((name) => !run.has(name))).toEqual([]);
  });
});
