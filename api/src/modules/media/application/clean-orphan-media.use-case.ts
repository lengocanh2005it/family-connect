import { Injectable, Logger } from "@nestjs/common";
import { Clock } from "../../../shared/clock.js";
import { AttachmentAccessRegistry } from "./attachment-access.js";
import { FileStorage, OrphanMediaStore } from "./media.ports.js";

/**
 * An upload has this long to be attached (a chat message today, a Moment
 * later). The app attaches right after uploading, so a day covers retries.
 * A file with no media row gets the same grace, which also covers an upload
 * that has written its file but not yet its row.
 */
export const ORPHAN_MEDIA_AGE_MS = 24 * 60 * 60 * 1000;
const BATCH_SIZE = 100;

export type OrphanMediaReport = { unattached: number; strayFiles: number };

/**
 * W3-N4 (#51): deletes photos nobody attached, and files on the volume whose
 * media row is gone. Idempotent: a second run finds nothing. The row goes
 * before its file, so a failed file delete leaves a stray file that the next
 * run removes, never a row that points at nothing.
 */
@Injectable()
export class CleanOrphanMediaUseCase {
  private readonly logger = new Logger("Retention");

  constructor(
    private readonly media: OrphanMediaStore,
    private readonly storage: FileStorage,
    private readonly attachments: AttachmentAccessRegistry,
    private readonly clock: Clock
  ) {}

  async execute(
    options: { dryRun?: boolean } = {}
  ): Promise<OrphanMediaReport> {
    const dryRun = options.dryRun ?? false;
    // With no attaching module registered every photo would look unattached.
    if (!this.attachments.hasPolicies()) {
      this.logger.warn("media: no attaching module registered, skipped");
      return { unattached: 0, strayFiles: 0 };
    }
    const cutoff = new Date(this.clock.now().getTime() - ORPHAN_MEDIA_AGE_MS);
    const report = {
      unattached: await this.cleanUnattached(cutoff, dryRun),
      strayFiles: await this.cleanStrayFiles(cutoff, dryRun),
    };
    const verb = dryRun ? "would delete" : "deleted";
    this.logger.log(
      `media: ${verb} ${report.unattached} unattached and ${report.strayFiles} stray files older than ${cutoff.toISOString()}`
    );
    return report;
  }

  private async cleanUnattached(cutoff: Date, dryRun: boolean) {
    let count = 0;
    let after: string | undefined;
    for (;;) {
      const batch = await this.media.listCreatedBefore(
        cutoff,
        after,
        BATCH_SIZE
      );
      if (batch.length === 0) return count;
      after = batch.at(-1)!.id;
      const attached = await this.attachments.attachedAmong(
        batch.map((media) => media.id)
      );
      for (const media of batch) {
        if (attached.has(media.id)) continue;
        count += 1;
        if (dryRun) continue;
        await this.media.delete(media.id);
        await this.storage.remove(media.storageKey);
      }
      if (batch.length < BATCH_SIZE) return count;
    }
  }

  private async cleanStrayFiles(cutoff: Date, dryRun: boolean) {
    const old = (await this.storage.list()).filter(
      (file) => file.modifiedAt < cutoff
    );
    let count = 0;
    for (let start = 0; start < old.length; start += BATCH_SIZE) {
      const keys = old.slice(start, start + BATCH_SIZE).map((file) => file.key);
      const known = await this.media.existingStorageKeys(keys);
      for (const key of keys) {
        if (known.has(key)) continue;
        count += 1;
        if (!dryRun) await this.storage.remove(key);
      }
    }
    return count;
  }
}
