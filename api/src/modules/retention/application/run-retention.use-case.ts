import { Injectable, Logger } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import {
  RETENTION_RULES,
  RetentionStore,
  type RetentionRule,
} from "./retention.ports.js";

export const RETENTION_BATCH_SIZE = 1000;

export type RetentionReport = Record<RetentionRule, number>;

/**
 * W3-N3: deletes data past its retention age. Safe to run any number of
 * times: each rule deletes in batches until nothing older than its cutoff is
 * left, and a second run finds nothing. A dry run only counts.
 */
@Injectable()
export class RunRetentionUseCase {
  private readonly logger = new Logger("Retention");

  constructor(
    private readonly store: RetentionStore,
    private readonly clock: Clock
  ) {}

  async execute(
    options: { dryRun?: boolean; batchSize?: number } = {}
  ): Promise<RetentionReport> {
    const { dryRun = false, batchSize = RETENTION_BATCH_SIZE } = options;
    const now = this.clock.now().getTime();
    const report = {} as RetentionReport;
    for (const [rule, ageMs] of Object.entries(RETENTION_RULES) as Array<
      [RetentionRule, number]
    >) {
      const cutoff = new Date(now - ageMs);
      report[rule] = dryRun
        ? await this.store.count(rule, cutoff)
        : await this.deleteAll(rule, cutoff, batchSize);
      this.logger.log(
        `${rule}: ${dryRun ? "would delete" : "deleted"} ${report[rule]} older than ${cutoff.toISOString()}`
      );
    }
    return report;
  }

  private async deleteAll(
    rule: RetentionRule,
    cutoff: Date,
    batchSize: number
  ): Promise<number> {
    let total = 0;
    for (;;) {
      const deleted = await this.store.deleteBatch(rule, cutoff, batchSize);
      total += deleted;
      if (deleted < batchSize) return total;
    }
  }
}
