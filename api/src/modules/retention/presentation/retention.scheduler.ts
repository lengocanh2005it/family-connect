import { Injectable, Logger } from "@nestjs/common";
import { Cron } from "@nestjs/schedule";
import { CleanOrphanMediaUseCase } from "../../media/application/clean-orphan-media.use-case.js";
import { RunRetentionUseCase } from "../application/run-retention.use-case.js";

/**
 * Runs the retention job inside the API process, every hour at minute 17.
 * The MVP deploys one API container (docs/srs/10-work-plan.md 11.2), so there
 * is no second instance to run it twice, and no host cron to set up.
 *
 * RETENTION_JOBS_ENABLED=false turns it off (it is off under Jest).
 * RETENTION_DRY_RUN=true only logs what each rule would delete.
 */
@Injectable()
export class RetentionScheduler {
  private readonly logger = new Logger("Retention");
  private running = false;

  constructor(
    private readonly retention: RunRetentionUseCase,
    private readonly orphanMedia: CleanOrphanMediaUseCase
  ) {}

  @Cron("0 17 * * * *", { name: "retention" })
  async run(): Promise<void> {
    const enabled =
      process.env.RETENTION_JOBS_ENABLED ??
      (process.env.NODE_ENV === "test" ? "false" : "true");
    // A slow run must not overlap the next one.
    if (enabled === "false" || this.running) return;
    this.running = true;
    try {
      const dryRun = process.env.RETENTION_DRY_RUN === "true";
      await this.retention.execute({ dryRun });
      await this.orphanMedia.execute({ dryRun });
    } catch (error) {
      this.logger.error(
        error instanceof Error ? (error.stack ?? error.message) : String(error)
      );
    } finally {
      this.running = false;
    }
  }
}
