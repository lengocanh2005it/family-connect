import { Injectable } from "@nestjs/common";
import { SyncClock } from "../../shared/sync-cursor.js";
import { PrismaService } from "./prisma.service.js";

/** The clock that stamps `updated_at` (see the sync migration's triggers). */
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
