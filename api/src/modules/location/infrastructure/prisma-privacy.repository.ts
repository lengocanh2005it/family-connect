import { Injectable } from "@nestjs/common";
import { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
import { Clock } from "../../../shared/clock.js";
import {
  PrivacyRepository,
  type DeletionReceipt,
  type LocationViewer,
  type PrivacyOverview,
} from "../application/privacy.repository.js";

@Injectable()
export class PrismaPrivacyRepository extends PrivacyRepository {
  constructor(
    private readonly prisma: PrismaService,
    private readonly clock: Clock
  ) {
    super();
  }

  overview(profileId: string): Promise<PrivacyOverview> {
    return this.prisma.$transaction(
      async (tx) => {
        const now = this.clock.now();
        const shares = await tx.locationShare.findMany({
          where: {
            owner_user_id: profileId,
            state: "ACTIVE",
            revoked_at: null,
            expires_at: { gt: now },
          },
          include: { recipients: true },
          orderBy: [{ started_at: "asc" }, { id: "asc" }],
        });
        const members = await tx.familyMember.findMany({
          where: {
            family_id: { in: shares.map((share) => share.family_id) },
            status: "ACTIVE",
          },
          select: {
            family_id: true,
            user_id: true,
            profile: { select: { display_name: true } },
          },
          orderBy: { user_id: "asc" },
        });
        const viewers = new Map<string, LocationViewer>();
        const sessions = shares.map((share) => {
          const recipients = share.recipients
            .map((recipient) => recipient.recipient_user_id)
            .sort();
          const ownerActive = members.some(
            (member) =>
              member.family_id === share.family_id &&
              member.user_id === profileId
          );
          const permitted = members
            .filter(
              (member) =>
                ownerActive &&
                member.family_id === share.family_id &&
                member.user_id !== profileId &&
                (share.visibility_mode === "FAMILY" ||
                  recipients.includes(member.user_id))
            )
            .map((member) => ({
              userId: member.user_id,
              displayName: member.profile.display_name,
            }));
          for (const viewer of permitted) viewers.set(viewer.userId, viewer);
          return {
            id: share.id,
            familyId: share.family_id,
            state: "ACTIVE" as const,
            visibilityMode: share.visibility_mode,
            recipients,
            startedAt: share.started_at.toISOString(),
            expiresAt: share.expires_at.toISOString(),
            viewers: permitted,
          };
        });
        return {
          sessions,
          viewers: [...viewers.values()].sort((left, right) =>
            left.userId.localeCompare(right.userId)
          ),
          updatedAt: now.toISOString(),
        };
      },
      { isolationLevel: "RepeatableRead" }
    );
  }

  async stopAll(profileId: string, commandId: string): Promise<void> {
    await this.prisma.$transaction(async (tx) => {
      await tx.$queryRaw`SELECT id FROM profiles WHERE id = ${profileId}::uuid FOR UPDATE`;
      const existing = await tx.stopAllSharingCommand.findUnique({
        where: {
          profile_id_command_id: {
            profile_id: profileId,
            command_id: commandId,
          },
        },
      });
      if (existing) return;
      const now = this.clock.now();
      await tx.locationShare.updateMany({
        where: {
          owner_user_id: profileId,
          state: "ACTIVE",
          revoked_at: null,
          expires_at: { gt: now },
        },
        data: { state: "STOPPED", revoked_at: now },
      });
      await tx.stopAllSharingCommand.create({
        data: {
          profile_id: profileId,
          command_id: commandId,
          executed_at: now,
        },
      });
    });
  }

  requestDeletion(
    profileId: string,
    requestId: string
  ): Promise<DeletionReceipt> {
    return this.prisma.$transaction(async (tx) => {
      await tx.$queryRaw`SELECT id FROM profiles WHERE id = ${profileId}::uuid FOR UPDATE`;
      const key = await tx.dataDeletionRequestKey.findUnique({
        where: {
          profile_id_request_id: {
            profile_id: profileId,
            request_id: requestId,
          },
        },
        include: { request: true },
      });
      let request = key?.request;
      if (!request) {
        request =
          (await tx.dataDeletionRequest.findFirst({
            where: { profile_id: profileId, state: "PENDING" },
          })) ??
          (await tx.dataDeletionRequest.create({
            data: { profile_id: profileId, request_id: requestId },
          }));
        await tx.dataDeletionRequestKey.create({
          data: {
            profile_id: profileId,
            request_id: requestId,
            canonical_request_id: request.request_id,
          },
        });
      }
      return {
        requestId: request.request_id,
        state: request.state,
        createdAt: request.created_at.toISOString(),
        resolvedAt: request.resolved_at?.toISOString() ?? null,
      };
    });
  }
}
