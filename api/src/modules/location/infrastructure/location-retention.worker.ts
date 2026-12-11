import {
  Injectable,
  Logger,
  type OnModuleDestroy,
  type OnModuleInit,
} from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import { LocationShareRepository } from "../application/location-share.repository.js";

export const LOCATION_RETENTION_BATCH_SIZE = 500;
export const LOCATION_SAMPLE_RETENTION_MS = 24 * 60 * 60_000;

@Injectable()
export class LocationRetentionWorker implements OnModuleInit, OnModuleDestroy {
  private readonly logger = new Logger(LocationRetentionWorker.name);
  private timer?: ReturnType<typeof setInterval>;

  constructor(
    private readonly shares: LocationShareRepository,
    private readonly clock: Clock
  ) {}

  onModuleInit(): void {
    if (process.env.LOCATION_RETENTION_WORKER === "off") return;
    this.timer = setInterval(() => {
      void this.processDue().catch((error: unknown) => {
        this.logger.error(error instanceof Error ? error.stack : String(error));
      });
    }, 30_000);
    this.timer.unref?.();
  }

  onModuleDestroy(): void {
    if (this.timer) clearInterval(this.timer);
  }

  async processDue(limit = LOCATION_RETENTION_BATCH_SIZE): Promise<void> {
    const now = this.clock.now();
    await this.shares.expireDueShares(now, limit);
    await this.shares.deleteSamplesReceivedBefore(
      new Date(now.getTime() - LOCATION_SAMPLE_RETENTION_MS),
      limit
    );
  }
}
