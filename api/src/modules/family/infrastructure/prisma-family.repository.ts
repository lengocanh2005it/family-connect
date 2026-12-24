import { Injectable } from "@nestjs/common";
import type { Prisma } from "@prisma/client";
import { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
import type { TransactionContext } from "../../../shared/transaction-runner.js";
import { avatarVersion } from "../../../shared/avatar-version.js";
import type {
  FamilyInviteForClaim,
  FamilyInviteForRevoke,
  FamilyInvitePreviewRow,
  FamilyInviteRepository,
  FamilyInviteSummary,
  NewFamilyInvite,
} from "../application/family-invite.repository.js";
import {
  FamilyLifecycleRepository,
  type MembershipRecord,
  type NewCleanupTask,
} from "../application/family-lifecycle.repository.js";
import type {
  CreateFamilyCommand,
  FamilyManagementRepository,
  FamilyRole,
} from "../application/family-management.repository.js";
import {
  FamilyRepository,
  FamilySummary,
} from "../application/family.repository.js";

const familySummary = { id: true, name: true } as const;
const activeMembership = (profileId: string) => ({
  some: { user_id: profileId, status: "ACTIVE" as const },
});
const creationKey = ({ profileId, requestId }: CreateFamilyCommand) => ({
  profile_id: profileId,
  request_id: requestId,
});

@Injectable()
export class PrismaFamilyRepository
  implements
    FamilyRepository,
    FamilyManagementRepository,
    FamilyInviteRepository,
    FamilyLifecycleRepository
{
  constructor(private readonly prisma: PrismaService) {}

  async lockProfile(context: TransactionContext, profileId: string) {
    const tx = context as unknown as Prisma.TransactionClient;
    await tx.$queryRaw`
      SELECT id
      FROM profiles
      WHERE id = ${profileId}::uuid
      FOR UPDATE
    `;
  }

  async findActiveMembershipFamilyId(
    context: TransactionContext,
    profileId: string
  ) {
    const tx = context as unknown as Prisma.TransactionClient;
    const membership = await tx.familyMember.findFirst({
      where: { user_id: profileId, status: "ACTIVE" },
      select: { family_id: true },
    });
    return membership?.family_id ?? null;
  }

  async lockActiveMemberRole(
    context: TransactionContext,
    familyId: string,
    profileId: string
  ) {
    if (!(await this.lockFamily(context, familyId))) return null;
    await this.lockProfile(context, profileId);
    const tx = context as unknown as Prisma.TransactionClient;
    const [member] = await tx.$queryRaw<{ role: FamilyRole }[]>`
      SELECT role::text AS role
      FROM family_members
      WHERE family_id = ${familyId}::uuid AND user_id = ${profileId}::uuid
        AND status = 'ACTIVE'
      FOR SHARE
    `;
    return member?.role ?? null;
  }

  async insertInvite(
    context: TransactionContext,
    invite: NewFamilyInvite
  ): Promise<void> {
    const tx = context as unknown as Prisma.TransactionClient;
    await tx.familyInvite.create({
      data: {
        family_id: invite.familyId,
        created_by: invite.profileId,
        token_hash: invite.tokenHash,
        expires_at: invite.expiresAt,
      },
    });
  }

  async findInviteFamilyId(context: TransactionContext, tokenHash: string) {
    const tx = context as unknown as Prisma.TransactionClient;
    const invite = await tx.familyInvite.findFirst({
      where: { token_hash: tokenHash },
      select: { family_id: true },
    });
    return invite?.family_id ?? null;
  }

  async lockFamilyForClaim(context: TransactionContext, familyId: string) {
    // Global lock order (#30 review): Family row first, then Profiles, then invite rows.
    return this.lockFamily(context, familyId);
  }

  async lockInviteForClaim(
    context: TransactionContext,
    tokenHash: string,
    familyId: string
  ): Promise<FamilyInviteForClaim | null> {
    const tx = context as unknown as Prisma.TransactionClient;
    const [invite] = await tx.$queryRaw<FamilyInviteForClaim[]>`
      SELECT id, family_id AS "familyId", created_by AS "createdBy", claimed_by AS "claimedBy",
             expires_at AS "expiresAt", revoked_at AS "revokedAt", used_at AS "usedAt"
      FROM family_invites
      WHERE token_hash = ${tokenHash} AND family_id = ${familyId}::uuid
      FOR UPDATE
    `;
    return invite ?? null;
  }

  readClaimFamily(context: TransactionContext, familyId: string) {
    const tx = context as unknown as Prisma.TransactionClient;
    return tx.family.findUniqueOrThrow({
      where: { id: familyId },
      select: familySummary,
    });
  }

  async readClaimMembership(
    context: TransactionContext,
    familyId: string,
    profileId: string
  ) {
    const tx = context as unknown as Prisma.TransactionClient;
    const [membership] = await tx.$queryRaw<
      { role: FamilyRole; status: "ACTIVE" | "INACTIVE" }[]
    >`
      SELECT role::text AS role, status::text AS status
      FROM family_members
      WHERE family_id = ${familyId}::uuid AND user_id = ${profileId}::uuid
      FOR SHARE
    `;
    return membership ?? null;
  }

  async insertClaimMembership(
    context: TransactionContext,
    familyId: string,
    profileId: string
  ) {
    const tx = context as unknown as Prisma.TransactionClient;
    const existing = await tx.familyMember.findUnique({
      where: {
        family_id_user_id: { family_id: familyId, user_id: profileId },
      },
      select: { status: true },
    });
    if (existing?.status === "ACTIVE") return false;
    if (existing) {
      await tx.familyMember.update({
        where: {
          family_id_user_id: { family_id: familyId, user_id: profileId },
        },
        data: {
          role: "MEMBER",
          status: "ACTIVE",
          status_text: null,
          status_emoji: null,
          status_expires_at: null,
        },
      });
      return true;
    }
    const result = await tx.familyMember.createMany({
      data: { family_id: familyId, user_id: profileId, role: "MEMBER" },
      skipDuplicates: true,
    });
    return result.count === 1;
  }

  async markInviteUsed(
    context: TransactionContext,
    inviteId: string,
    profileId: string,
    usedAt: Date
  ) {
    const tx = context as unknown as Prisma.TransactionClient;
    await tx.familyInvite.update({
      where: { id: inviteId },
      data: { used_at: usedAt, claimed_by: profileId },
    });
  }

  async readInviteForPreview(
    tokenHash: string
  ): Promise<FamilyInvitePreviewRow | null> {
    const invite = await this.prisma.familyInvite.findUnique({
      where: { token_hash: tokenHash },
      select: {
        created_by: true,
        expires_at: true,
        revoked_at: true,
        used_at: true,
        family: { select: { name: true } },
        creator: { select: { display_name: true } },
      },
    });
    if (!invite) return null;
    return {
      familyName: invite.family.name,
      inviterName: invite.creator?.display_name ?? null,
      createdBy: invite.created_by,
      expiresAt: invite.expires_at,
      revokedAt: invite.revoked_at,
      usedAt: invite.used_at,
    };
  }

  async listOutstandingInvites(
    context: TransactionContext,
    familyId: string,
    now: Date
  ): Promise<FamilyInviteSummary[]> {
    const tx = context as unknown as Prisma.TransactionClient;
    const rows = await tx.familyInvite.findMany({
      where: {
        family_id: familyId,
        used_at: null,
        revoked_at: null,
        expires_at: { gt: now },
      },
      orderBy: [{ created_at: "desc" }, { id: "desc" }],
      select: {
        id: true,
        created_at: true,
        expires_at: true,
        revoked_at: true,
      },
    });
    return rows.map((row) => ({
      id: row.id,
      createdAt: row.created_at,
      expiresAt: row.expires_at,
      revokedAt: row.revoked_at,
    }));
  }

  async lockInviteById(
    context: TransactionContext,
    inviteId: string,
    familyId: string
  ): Promise<FamilyInviteForRevoke | null> {
    const tx = context as unknown as Prisma.TransactionClient;
    const [invite] = await tx.$queryRaw<FamilyInviteForRevoke[]>`
      SELECT id, created_at AS "createdAt", expires_at AS "expiresAt",
             revoked_at AS "revokedAt", used_at AS "usedAt"
      FROM family_invites
      WHERE id = ${inviteId}::uuid AND family_id = ${familyId}::uuid
      FOR UPDATE
    `;
    return invite ?? null;
  }

  async markInviteRevoked(
    context: TransactionContext,
    inviteId: string,
    revokedAt: Date
  ) {
    const tx = context as unknown as Prisma.TransactionClient;
    await tx.familyInvite.update({
      where: { id: inviteId },
      data: { revoked_at: revokedAt },
    });
  }

  findForActiveMember(
    familyId: string,
    profileId: string
  ): Promise<FamilySummary | null> {
    return this.prisma.family.findFirst({
      where: {
        id: familyId,
        family_members: activeMembership(profileId),
      },
      select: familySummary,
    });
  }

  async reserveCreation(
    context: TransactionContext,
    command: CreateFamilyCommand
  ) {
    const tx = context as unknown as Prisma.TransactionClient;
    // A concurrent insert waits on this key. Read Committed makes the winner visible on retry.
    const result = await tx.familyCreateRequest.createMany({
      data: { ...creationKey(command), original_name: command.name },
      skipDuplicates: true,
    });
    return result.count === 1;
  }

  async createFamily(
    context: TransactionContext,
    command: CreateFamilyCommand
  ) {
    const tx = context as unknown as Prisma.TransactionClient;
    const family = await tx.family.create({
      data: {
        name: command.name,
        family_members: {
          create: {
            user_id: command.profileId,
            role: "OWNER",
            status: "ACTIVE",
          },
        },
      },
      select: familySummary,
    });
    await tx.familyCreateRequest.update({
      where: { profile_id_request_id: creationKey(command) },
      data: { family_id: family.id },
    });
    return family;
  }

  async findAccessibleCreation(
    context: TransactionContext,
    command: CreateFamilyCommand
  ) {
    const tx = context as unknown as Prisma.TransactionClient;
    const request = await tx.familyCreateRequest.findUnique({
      where: { profile_id_request_id: creationKey(command) },
      select: { original_name: true, family_id: true },
    });
    if (!request?.family_id) return null;
    const family = await tx.family.findFirst({
      where: {
        id: request.family_id,
        family_members: activeMembership(command.profileId),
      },
      select: familySummary,
    });
    return family && { family, originalName: request.original_name };
  }

  async listForProfile(profileId: string) {
    const memberships = await this.prisma.familyMember.findMany({
      where: { user_id: profileId, status: "ACTIVE" },
      orderBy: [{ joined_at: "desc" }, { family_id: "asc" }],
      select: { role: true, family: { select: familySummary } },
    });
    return memberships.map(({ family, role }) => ({ ...family, role }));
  }

  async lockFamily(context: TransactionContext, familyId: string) {
    const tx = context as unknown as Prisma.TransactionClient;
    const [family] = await tx.$queryRaw<{ id: string }[]>`
      SELECT id FROM families WHERE id = ${familyId}::uuid FOR UPDATE
    `;
    return Boolean(family);
  }

  async findActiveMembershipRole(
    context: TransactionContext,
    familyId: string,
    profileId: string
  ) {
    const tx = context as unknown as Prisma.TransactionClient;
    const [row] = await tx.$queryRaw<{ role: FamilyRole }[]>`
      SELECT role::text AS role
      FROM family_members
      WHERE family_id = ${familyId}::uuid AND user_id = ${profileId}::uuid
        AND status = 'ACTIVE'
    `;
    return row?.role ?? null;
  }

  async lockProfiles(context: TransactionContext, profileIds: string[]) {
    const tx = context as unknown as Prisma.TransactionClient;
    // Stable UUID order: the Family row is already locked, profiles follow.
    for (const profileId of [...new Set(profileIds)].sort()) {
      await tx.$queryRaw`
        SELECT id FROM profiles WHERE id = ${profileId}::uuid FOR UPDATE
      `;
    }
  }

  async findCommand(
    context: TransactionContext,
    profileId: string,
    requestId: string
  ) {
    const tx = context as unknown as Prisma.TransactionClient;
    const row = await tx.familyLifecycleCommand.findUnique({
      where: {
        profile_id_request_id: { profile_id: profileId, request_id: requestId },
      },
      select: {
        action: true,
        target_family_id: true,
        transfer_to_user_id: true,
      },
    });
    return (
      row && {
        action: row.action,
        familyId: row.target_family_id,
        transferToUserId: row.transfer_to_user_id,
      }
    );
  }

  async insertCommand(
    context: TransactionContext,
    command: {
      profileId: string;
      requestId: string;
      action: "LEAVE" | "DISSOLVE" | "REMOVE";
      familyId: string;
      transferToUserId: string | null;
    }
  ) {
    const tx = context as unknown as Prisma.TransactionClient;
    await tx.familyLifecycleCommand.create({
      data: {
        profile_id: command.profileId,
        request_id: command.requestId,
        action: command.action,
        family_id: command.familyId,
        target_family_id: command.familyId,
        transfer_to_user_id: command.transferToUserId,
      },
    });
  }

  async findMembership(
    context: TransactionContext,
    familyId: string,
    profileId: string
  ): Promise<MembershipRecord | null> {
    const tx = context as unknown as Prisma.TransactionClient;
    const [row] = await tx.$queryRaw<MembershipRecord[]>`
      SELECT role::text AS role, status::text AS status
      FROM family_members
      WHERE family_id = ${familyId}::uuid AND user_id = ${profileId}::uuid
      FOR UPDATE
    `;
    return row ?? null;
  }

  async setMembershipInactive(
    context: TransactionContext,
    familyId: string,
    profileId: string
  ) {
    const tx = context as unknown as Prisma.TransactionClient;
    await tx.familyMember.update({
      where: { family_id_user_id: { family_id: familyId, user_id: profileId } },
      data: { status: "INACTIVE" },
    });
  }

  async promoteToOwner(
    context: TransactionContext,
    familyId: string,
    profileId: string
  ) {
    const tx = context as unknown as Prisma.TransactionClient;
    await tx.familyMember.update({
      where: { family_id_user_id: { family_id: familyId, user_id: profileId } },
      data: { role: "OWNER" },
    });
  }

  async collectDissolveData(context: TransactionContext, familyId: string) {
    const tx = context as unknown as Prisma.TransactionClient;
    const [media, members] = await Promise.all([
      tx.mediaObject.findMany({
        where: { family_id: familyId },
        select: { storage_path: true },
      }),
      tx.familyMember.findMany({
        where: { family_id: familyId, status: "ACTIVE" },
        select: { user_id: true },
      }),
    ]);
    return {
      mediaPaths: media.map(({ storage_path }) => storage_path),
      activeMemberIds: members.map(({ user_id }) => user_id),
    };
  }

  async deleteFamily(context: TransactionContext, familyId: string) {
    const tx = context as unknown as Prisma.TransactionClient;
    await tx.family.delete({ where: { id: familyId } });
  }

  async createCleanupTasks(
    context: TransactionContext,
    tasks: NewCleanupTask[]
  ) {
    if (tasks.length === 0) return;
    const tx = context as unknown as Prisma.TransactionClient;
    await tx.familyCleanupTask.createMany({
      data: tasks.map((task) => ({
        dedup_key: task.dedupKey,
        kind: task.kind,
        family_id: task.familyId,
        user_id: task.userId ?? null,
        storage_path: task.storagePath ?? null,
      })),
      skipDuplicates: true,
    });
  }

  async findDueCleanupTasks(now: Date, limit: number) {
    const rows = await this.prisma.familyCleanupTask.findMany({
      where: { completed_at: null, next_attempt_at: { lte: now } },
      orderBy: [{ created_at: "asc" }, { id: "asc" }],
      take: limit,
      select: {
        id: true,
        dedup_key: true,
        kind: true,
        family_id: true,
        user_id: true,
        storage_path: true,
        attempts: true,
      },
    });
    return rows.map((row) => ({
      id: row.id,
      dedupKey: row.dedup_key,
      kind: row.kind,
      familyId: row.family_id,
      userId: row.user_id,
      storagePath: row.storage_path,
      attempts: row.attempts,
    }));
  }

  async completeCleanupTask(taskId: string, at: Date) {
    await this.prisma.familyCleanupTask.update({
      where: { id: taskId },
      data: { completed_at: at, last_error: null },
    });
  }

  async rescheduleCleanupTask(
    taskId: string,
    attempts: number,
    nextAttemptAt: Date,
    error: string
  ) {
    await this.prisma.familyCleanupTask.update({
      where: { id: taskId },
      data: { attempts, next_attempt_at: nextAttemptAt, last_error: error },
    });
  }

  async findMembersForActiveMember(
    familyId: string,
    profileId: string,
    now: Date
  ) {
    const members = await this.prisma.familyMember.findMany({
      where: {
        family_id: familyId,
        status: "ACTIVE",
        family: { family_members: activeMembership(profileId) },
      },
      orderBy: [{ role: "asc" }, { joined_at: "asc" }, { user_id: "asc" }],
      select: {
        user_id: true,
        role: true,
        status_text: true,
        status_emoji: true,
        status_expires_at: true,
        profile: { select: { display_name: true, avatar_path: true } },
      },
    });
    // An authorized requester has an active row in this same result.
    if (members.length === 0) return null;
    return members.map(
      ({
        user_id,
        role,
        profile,
        status_text,
        status_emoji,
        status_expires_at,
      }) => {
        const active = status_expires_at !== null && status_expires_at > now;
        return {
          userId: user_id,
          displayName: profile.display_name,
          avatarVersion: avatarVersion(profile.avatar_path),
          role,
          statusText: active ? status_text : null,
          statusEmoji: active ? status_emoji : null,
          statusExpiresAt: active ? status_expires_at.toISOString() : null,
        };
      }
    );
  }

  async setMemberStatus(
    context: TransactionContext,
    familyId: string,
    userId: string,
    status: {
      statusText: string;
      statusEmoji: string | null;
      statusExpiresAt: Date;
    }
  ) {
    const tx = context as unknown as Prisma.TransactionClient;
    await tx.familyMember.update({
      where: { family_id_user_id: { family_id: familyId, user_id: userId } },
      data: {
        status_text: status.statusText,
        status_emoji: status.statusEmoji,
        status_expires_at: status.statusExpiresAt,
      },
    });
  }

  async clearMemberStatus(
    context: TransactionContext,
    familyId: string,
    userId: string
  ) {
    const tx = context as unknown as Prisma.TransactionClient;
    await tx.familyMember.update({
      where: { family_id_user_id: { family_id: familyId, user_id: userId } },
      data: { status_text: null, status_emoji: null, status_expires_at: null },
    });
  }
}
