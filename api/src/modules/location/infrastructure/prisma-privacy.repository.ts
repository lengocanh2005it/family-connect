import { Injectable } from "@nestjs/common";
import type { Prisma } from "@prisma/client";
import type { TransactionContext } from "../../../shared/transaction-runner.js";
import {
  PrivacyRepository,
  type DeletionRequestRow,
  type FamilyMemberView,
  type PrivacyShareRow,
} from "../application/privacy.repository.js";

type DeletionRecord = {
  request_id: string;
  state: "PENDING" | "RESOLVED";
  created_at: Date;
  resolved_at: Date | null;
};

const mapDeletion = (row: DeletionRecord): DeletionRequestRow => ({
  requestId: row.request_id,
  state: row.state,
  createdAt: row.created_at,
  resolvedAt: row.resolved_at,
});

const client = (context: TransactionContext) =>
  context as unknown as Prisma.TransactionClient;

@Injectable()
export class PrismaPrivacyRepository extends PrivacyRepository {
  async listActiveShares(
    context: TransactionContext,
    profileId: string,
    now: Date
  ): Promise<PrivacyShareRow[]> {
    const shares = await client(context).locationShare.findMany({
      where: {
        owner_user_id: profileId,
        state: "ACTIVE",
        revoked_at: null,
        expires_at: { gt: now },
      },
      include: { recipients: true },
      orderBy: [{ started_at: "asc" }, { id: "asc" }],
    });
    return shares.map((share) => ({
      id: share.id,
      familyId: share.family_id,
      visibilityMode: share.visibility_mode,
      recipients: share.recipients.map(
        (recipient) => recipient.recipient_user_id
      ),
      startedAt: share.started_at,
      expiresAt: share.expires_at,
    }));
  }

  async listActiveMembers(
    context: TransactionContext,
    familyIds: string[]
  ): Promise<FamilyMemberView[]> {
    const members = await client(context).familyMember.findMany({
      where: { family_id: { in: familyIds }, status: "ACTIVE" },
      select: {
        family_id: true,
        user_id: true,
        profile: { select: { display_name: true } },
      },
      orderBy: { user_id: "asc" },
    });
    return members.map((member) => ({
      familyId: member.family_id,
      userId: member.user_id,
      displayName: member.profile.display_name,
    }));
  }

  async lockProfile(
    context: TransactionContext,
    profileId: string
  ): Promise<void> {
    await client(context)
      .$queryRaw`SELECT id FROM profiles WHERE id = ${profileId}::uuid FOR UPDATE`;
  }

  async findStopAllCommand(
    context: TransactionContext,
    profileId: string,
    commandId: string
  ): Promise<boolean> {
    const command = await client(context).stopAllSharingCommand.findUnique({
      where: {
        profile_id_command_id: {
          profile_id: profileId,
          command_id: commandId,
        },
      },
    });
    return command !== null;
  }

  async revokeActiveShares(
    context: TransactionContext,
    profileId: string,
    now: Date
  ): Promise<void> {
    await client(context).locationShare.updateMany({
      where: {
        owner_user_id: profileId,
        state: "ACTIVE",
        revoked_at: null,
        expires_at: { gt: now },
      },
      data: { state: "STOPPED", revoked_at: now },
    });
  }

  async recordStopAllCommand(
    context: TransactionContext,
    profileId: string,
    commandId: string,
    executedAt: Date
  ): Promise<void> {
    await client(context).stopAllSharingCommand.create({
      data: {
        profile_id: profileId,
        command_id: commandId,
        executed_at: executedAt,
      },
    });
  }

  async findDeletionByRequestId(
    context: TransactionContext,
    profileId: string,
    requestId: string
  ): Promise<DeletionRequestRow | null> {
    const key = await client(context).dataDeletionRequestKey.findUnique({
      where: {
        profile_id_request_id: { profile_id: profileId, request_id: requestId },
      },
      include: { request: true },
    });
    return key ? mapDeletion(key.request) : null;
  }

  async findPendingDeletion(
    context: TransactionContext,
    profileId: string
  ): Promise<DeletionRequestRow | null> {
    const row = await client(context).dataDeletionRequest.findFirst({
      where: { profile_id: profileId, state: "PENDING" },
    });
    return row ? mapDeletion(row) : null;
  }

  async createDeletionRequest(
    context: TransactionContext,
    profileId: string,
    requestId: string
  ): Promise<DeletionRequestRow> {
    const row = await client(context).dataDeletionRequest.create({
      data: { profile_id: profileId, request_id: requestId },
    });
    return mapDeletion(row);
  }

  async recordDeletionAlias(
    context: TransactionContext,
    profileId: string,
    requestId: string,
    canonicalRequestId: string
  ): Promise<void> {
    await client(context).dataDeletionRequestKey.create({
      data: {
        profile_id: profileId,
        request_id: requestId,
        canonical_request_id: canonicalRequestId,
      },
    });
  }
}
