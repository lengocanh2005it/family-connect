import { Injectable } from "@nestjs/common";
import { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
import type { SyncPosition } from "../../../shared/sync-cursor.js";
import { MomentChangesRepository } from "../application/moment-changes.repository.js";
import type { MomentRecord } from "../application/moment.repository.js";
import { mapMoment, momentInclude } from "./prisma-moment.repository.js";

@Injectable()
export class PrismaMomentChangesRepository extends MomentChangesRepository {
  constructor(private readonly prisma: PrismaService) {
    super();
  }

  async listChanges(
    familyId: string,
    after: SyncPosition | null,
    limit: number,
    memberSince: Date,
    viewerId: string
  ): Promise<MomentRecord[]> {
    const rows = await this.prisma.moment.findMany({
      where: {
        family_id: familyId,
        ...(after
          ? {
              OR: [
                { updated_at: { gt: after.updatedAt } },
                { updated_at: after.updatedAt, id: { gt: after.id } },
              ],
              NOT: {
                deleted_at: { not: null },
                updated_at: { lt: memberSince },
              },
            }
          : { deleted_at: null }),
      },
      orderBy: [{ updated_at: "asc" }, { id: "asc" }],
      take: limit,
      include: momentInclude,
    });
    return rows.map((row) => mapMoment(row, viewerId));
  }
}
