import { Injectable } from "@nestjs/common";
import { SyncClock } from "../../shared/sync-cursor.js";
import { PrismaService } from "./prisma.service.js";

/** The clock the `sync_touch_updated_at` trigger stamps `updated_at` with. */
@Injectable()
export class PrismaSyncClock extends SyncClock {
  constructor(private readonly prisma: PrismaService) {
    super();
  }

  async now(): Promise<Date> {
    const [row] = await this.prisma.$queryRaw<{ now: Date }[]>`
      SELECT clock_timestamp() AS now
    `;
    return row!.now;
  }
}
