import {
  Injectable,
  Logger,
  type OnModuleDestroy,
  type OnModuleInit,
} from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import { MediaRepository } from "../application/media.repository.js";

export const ORPHAN_MEDIA_BATCH_SIZE = 500;
export const ORPHAN_MEDIA_GRACE_MS = 24 * 60 * 60_000;

@Injectable()
export class OrphanMediaCleanupWorker implements OnModuleInit, OnModuleDestroy {
  private readonly logger = new Logger(OrphanMediaCleanupWorker.name);
  private timer?: ReturnType<typeof setInterval>;

  constructor(
    private readonly media: MediaRepository,
    private readonly clock: Clock
  ) {}

  onModuleInit(): void {
    if (process.env.ORPHAN_MEDIA_CLEANUP_WORKER === "off") return;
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

  async processDue(limit = ORPHAN_MEDIA_BATCH_SIZE): Promise<number> {
    const createdBefore = new Date(
      this.clock.now().getTime() - ORPHAN_MEDIA_GRACE_MS
    );
    const candidates = await this.media.findOrphansCreatedBefore(
      createdBefore,
      limit
    );
    if (candidates.length === 0) return 0;
    return this.media.deleteOrphansCreatedBefore(
      candidates.map((candidate) => candidate.id),
      createdBefore
    );
  }
}
