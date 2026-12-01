import type { Clock } from "../../../shared/clock.js";
import {
  RETENTION_RULES,
  RetentionStore,
  type RetentionRule,
} from "./retention.ports.js";
import { RunRetentionUseCase } from "./run-retention.use-case.js";

const NOW = new Date("2026-12-10T03:00:00.000Z");
const clock: Clock = { now: () => NOW };

/** Rows as (rule, timestamp); a row is old when its timestamp is before the cutoff. */
class FakeStore extends RetentionStore {
  rows: Array<{ rule: RetentionRule; at: Date }> = [];
  batches: number[] = [];

  async count(rule: RetentionRule, cutoff: Date): Promise<number> {
    return this.rows.filter((row) => row.rule === rule && row.at < cutoff)
      .length;
  }

  async deleteBatch(
    rule: RetentionRule,
    cutoff: Date,
    limit: number
  ): Promise<number> {
    const doomed = this.rows
      .filter((row) => row.rule === rule && row.at < cutoff)
      .slice(0, limit);
    this.rows = this.rows.filter((row) => !doomed.includes(row));
    this.batches.push(doomed.length);
    return doomed.length;
  }
}

const ago = (ms: number) => new Date(NOW.getTime() - ms);

describe("RunRetentionUseCase", () => {
  let store: FakeStore;
  let job: RunRetentionUseCase;

  beforeEach(() => {
    store = new FakeStore();
    job = new RunRetentionUseCase(store, clock);
  });

  it("deletes only rows past each rule's age, measured from the clock", async () => {
    const sampleAge = RETENTION_RULES["location-samples"];
    store.rows = [
      { rule: "location-samples", at: ago(sampleAge + 1) },
      { rule: "location-samples", at: ago(sampleAge - 1) },
      { rule: "auth-sessions", at: ago(sampleAge + 1) },
    ];

    const report = await job.execute();

    expect(report["location-samples"]).toBe(1);
    expect(report["auth-sessions"]).toBe(0);
    expect(store.rows).toEqual([
      { rule: "location-samples", at: ago(sampleAge - 1) },
      { rule: "auth-sessions", at: ago(sampleAge + 1) },
    ]);
  });

  it("deletes in batches until a batch comes back short", async () => {
    store.rows = Array.from({ length: 5 }, () => ({
      rule: "family-invites" as const,
      at: ago(RETENTION_RULES["family-invites"] + 1),
    }));

    const report = await job.execute({ batchSize: 2 });

    expect(report["family-invites"]).toBe(5);
    expect(store.batches.filter((size) => size > 0)).toEqual([2, 2, 1]);
  });

  it("is idempotent: a second run deletes nothing", async () => {
    store.rows = [
      {
        rule: "notification-tombstones",
        at: ago(RETENTION_RULES["notification-tombstones"] + 1),
      },
    ];

    await job.execute();
    const second = await job.execute();

    expect(Object.values(second).every((count) => count === 0)).toBe(true);
  });

  it("only counts in a dry run", async () => {
    store.rows = [
      {
        rule: "location-shares",
        at: ago(RETENTION_RULES["location-shares"] + 1),
      },
    ];

    const report = await job.execute({ dryRun: true });

    expect(report["location-shares"]).toBe(1);
    expect(store.rows).toHaveLength(1);
    expect(store.batches).toEqual([]);
  });
});
