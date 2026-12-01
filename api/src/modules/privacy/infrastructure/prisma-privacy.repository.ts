import { Injectable } from "@nestjs/common";
import { Prisma } from "@prisma/client";
import { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
import {
  DeletionRequestRecord,
  MyActiveShare,
  PrivacyRepository,
} from "../application/privacy.repository.js";

@Injectable()
export class PrismaPrivacyRepository extends PrivacyRepository {
  constructor(private readonly prisma: PrismaService) {
    super();
  }

  async listMyActiveShares(
    profileId: string,
    now: Date
  ): Promise<MyActiveShare[]> {
    const shares = await this.prisma.locationShare.findMany({
      where: {
        owner_user_id: profileId,
        state: "ACTIVE",
        revoked_at: null,
        expires_at: { gt: now },
        // A share in a family the caller has left is not listed.
        family: {
          family_members: { some: { user_id: profileId, status: "ACTIVE" } },
        },
      },
      orderBy: { started_at: "desc" },
      include: {
        family: {
          select: {
            name: true,
            family_members: {
              where: { status: "ACTIVE", user_id: { not: profileId } },
              orderBy: { joined_at: "asc" },
              select: {
                user_id: true,
                profile: { select: { display_name: true } },
              },
            },
          },
        },
        recipients: { select: { recipient_user_id: true } },
      },
    });
    return shares.map((share) => {
      const members = share.family.family_members;
      const recipients = new Set(
        share.recipients.map((r) => r.recipient_user_id)
      );
      const viewers =
        share.visibility_mode === "FAMILY"
          ? members
          : members.filter((member) => recipients.has(member.user_id));
      return {
        shareId: share.id,
        familyId: share.family_id,
        familyName: share.family.name,
        visibilityMode: share.visibility_mode,
        startedAt: share.started_at,
        expiresAt: share.expires_at,
        viewers: viewers.map((member) => ({
          userId: member.user_id,
          displayName: member.profile.display_name,
        })),
      };
    });
  }

  async createDeletionRequest(data: {
    id: string;
    profileId: string;
    reason: string | null;
    createdAt: Date;
  }): Promise<{ request: DeletionRequestRecord; created: boolean }> {
    const pending = await this.findPending(data.profileId);
    if (pending) return { request: pending, created: false };
    try {
      const row = await this.prisma.dataDeletionRequest.create({
        data: {
          id: data.id,
          profile_id: data.profileId,
          reason: data.reason,
          created_at: data.createdAt,
        },
      });
      return { request: toRecord(row), created: true };
    } catch (error) {
      // Two taps at once: the partial unique index lets only one PENDING row in.
      if (
        error instanceof Prisma.PrismaClientKnownRequestError &&
        error.code === "P2002"
      ) {
        const winner = await this.findPending(data.profileId);
        if (winner) return { request: winner, created: false };
      }
      throw error;
    }
  }

  private async findPending(
    profileId: string
  ): Promise<DeletionRequestRecord | null> {
    const row = await this.prisma.dataDeletionRequest.findFirst({
      where: { profile_id: profileId, status: "PENDING" },
    });
    return row ? toRecord(row) : null;
  }
}

function toRecord(row: {
  id: string;
  status: "PENDING" | "DONE";
  created_at: Date;
}): DeletionRequestRecord {
  return { id: row.id, status: row.status, createdAt: row.created_at };
}
