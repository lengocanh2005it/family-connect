import {
  Injectable,
  Logger,
  type OnModuleDestroy,
  type OnModuleInit,
} from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import { MediaStoragePort } from "../../moments/application/media-storage.port.js";
import { RealtimeEvictionPort } from "../../realtime/application/realtime-eviction.port.js";
import { FamilyLifecycleRepository } from "../application/family-lifecycle.repository.js";

export const cleanupMaxAttempts = 10;

/** Bounded exponential backoff: 1s, 2s, 4s, … capped at 5 minutes. */
export function cleanupBackoffMs(attempts: number): number {
  return Math.min(1000 * 2 ** Math.max(0, attempts - 1), 5 * 60_000);
}

/**
 * Minimal durable cleanup worker: polls due FamilyCleanupTask rows and applies
 * them idempotently. Post-commit only; failures reschedule, never undo a
 * committed mutation. No queue service or new dependency.
 */
@Injectable()
export class FamilyCleanupWorker implements OnModuleInit, OnModuleDestroy {
  private readonly logger = new Logger(FamilyCleanupWorker.name);
  private timer?: ReturnType<typeof setInterval>;

  constructor(
    private readonly tasks: FamilyLifecycleRepository,
    private readonly media: MediaStoragePort,
    private readonly eviction: RealtimeEvictionPort,
    private readonly clock: Clock
  ) {}

  onModuleInit(): void {
    if (process.env.FAMILY_CLEANUP_WORKER === "off") return;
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

  async processDue(limit = 20): Promise<number> {
    const due = await this.tasks.findDueCleanupTasks(this.clock.now(), limit);
    let processed = 0;
    for (const task of due) {
      try {
        if (task.kind === "MEDIA_DELETE") {
          if (task.storagePath) await this.media.delete(task.storagePath);
        } else if (task.userId) {
          await this.eviction.evictFromFamily(task.userId, task.familyId);
        }
        await this.tasks.completeCleanupTask(task.id, this.clock.now());
        processed++;
      } catch (error) {
        const attempts = task.attempts + 1;
        const message = error instanceof Error ? error.message : String(error);
        const next =
          attempts >= cleanupMaxAttempts
            ? new Date(this.clock.now().getTime() + 24 * 60 * 60_000)
            : new Date(this.clock.now().getTime() + cleanupBackoffMs(attempts));
        await this.tasks.rescheduleCleanupTask(
          task.id,
          attempts,
          next,
          message
        );
      }
    }
    return processed;
  }
}
