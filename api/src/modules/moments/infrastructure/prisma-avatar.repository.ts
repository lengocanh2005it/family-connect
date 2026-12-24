import { Injectable } from "@nestjs/common";
import { FamilyMemberStatus } from "@prisma/client";
import { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
import { FamilyLifecycleRepository } from "../../family/application/family-lifecycle.repository.js";
import { AvatarRepository } from "../application/avatar.repository.js";

@Injectable()
export class PrismaAvatarRepository extends AvatarRepository {
  constructor(
    private readonly prisma: PrismaService,
    private readonly cleanupTasks: FamilyLifecycleRepository
  ) {
    super();
  }

  async replace(
    profileId: string,
    storagePath: string | null
  ): Promise<boolean> {
    return this.prisma.$transaction(async (transaction) => {
      // The lock makes two uploads at once queue each other's file, not the same one.
      const [current] = await transaction.$queryRaw<
        Array<{ avatar_path: string | null }>
      >`SELECT avatar_path FROM profiles WHERE id = ${profileId}::uuid FOR UPDATE`;
      if (!current) return false;

      await transaction.profile.update({
        where: { id: profileId },
        data: { avatar_path: storagePath },
        select: { id: true },
      });
      if (current.avatar_path !== null) {
        await this.cleanupTasks.createCleanupTasks(transaction as never, [
          {
            dedupKey: `media:avatar:${current.avatar_path}`,
            kind: "MEDIA_DELETE",
            // A picture belongs to no Family. The column has no foreign key and
            // MEDIA_DELETE reads only the path, so the task names the Profile.
            familyId: profileId,
            storagePath: current.avatar_path,
          },
        ]);
      }
      return true;
    });
  }

  async findPathVisibleTo(
    profileId: string,
    callerId: string
  ): Promise<string | null> {
    const profile = await this.prisma.profile.findFirst({
      where: {
        id: profileId,
        OR: [
          { id: callerId },
          { id: profileId },
          {
            family_members: {
              some: {
                status: FamilyMemberStatus.ACTIVE,
                family: {
                  family_members: {
                    some: {
                      user_id: callerId,
                      status: FamilyMemberStatus.ACTIVE,
                    },
                  },
                },
              },
            },
          },
        ],
      },
      select: { avatar_path: true },
    });
    return profile?.avatar_path ?? null;
  }
}
