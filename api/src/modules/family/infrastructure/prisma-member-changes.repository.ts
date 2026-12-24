import { Injectable } from "@nestjs/common";
import { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
import type { SyncPosition } from "../../../shared/sync-cursor.js";
import { avatarVersion } from "../../../shared/avatar-version.js";
import {
  MemberChange,
  MemberChangesRepository,
} from "../application/member-changes.repository.js";

@Injectable()
export class PrismaMemberChangesRepository extends MemberChangesRepository {
  constructor(private readonly prisma: PrismaService) {
    super();
  }

  async listChanges(
    familyId: string,
    after: SyncPosition | null,
    limit: number,
    memberSince: Date
  ): Promise<MemberChange[]> {
    const rows = await this.prisma.familyMember.findMany({
      where: {
        family_id: familyId,
        ...(after
          ? {
              OR: [
                { updated_at: { gt: after.updatedAt } },
                { updated_at: after.updatedAt, user_id: { gt: after.id } },
              ],
              NOT: { status: "INACTIVE", updated_at: { lt: memberSince } },
            }
          : { status: "ACTIVE" }),
      },
      orderBy: [{ updated_at: "asc" }, { user_id: "asc" }],
      take: limit,
      select: {
        user_id: true,
        role: true,
        status: true,
        updated_at: true,
        profile: { select: { display_name: true, avatar_path: true } },
      },
    });
    return rows.map((row) => ({
      id: row.user_id,
      displayName: row.profile.display_name,
      avatarVersion: avatarVersion(row.profile.avatar_path),
      role: row.role,
      updatedAt: row.updated_at,
      deletedAt: row.status === "ACTIVE" ? null : row.updated_at,
    }));
  }
}
