import { Injectable } from "@nestjs/common";
import type { Prisma } from "@prisma/client";
import { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
import type { SyncPosition } from "../../../shared/sync-cursor.js";
import type { TransactionContext } from "../../../shared/transaction-runner.js";
import type {
  ClaimableInvite,
  FamilyInviteRepository,
  NewFamilyInvite,
} from "../application/family-invite.repository.js";
import type {
  CreateFamilyCommand,
  FamilyManagementRepository,
  FamilyRole,
} from "../application/family-management.repository.js";
import {
  FamilyRepository,
  FamilySummary,
} from "../application/family.repository.js";
import type {
  MemberChange,
  MemberChangesRepository,
} from "../application/member-changes.repository.js";
import type {
  ActiveMember,
  MembershipRepository,
} from "../application/membership.repository.js";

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
    MemberChangesRepository,
    MembershipRepository
{
  constructor(private readonly prisma: PrismaService) {}

  async lockActiveMemberRole(
    context: TransactionContext,
    familyId: string,
    profileId: string
  ) {
    const tx = context as unknown as Prisma.TransactionClient;
    // Keep the invite's FK rows and the caller's active membership valid through the insert.
    const [member] = await tx.$queryRaw<{ role: FamilyRole }[]>`
      SELECT m.role::text AS role
      FROM families AS f
      JOIN profiles AS p ON p.id = ${profileId}::uuid
      JOIN family_members AS m ON m.family_id = f.id AND m.user_id = p.id
      WHERE f.id = ${familyId}::uuid AND m.status = 'ACTIVE'
      FOR KEY SHARE OF f, p FOR SHARE OF m
    `;
    return member?.role ?? null;
  }

  async insertInvite(
    context: TransactionContext,
    invite: NewFamilyInvite
  ): Promise<string> {
    const tx = context as unknown as Prisma.TransactionClient;
    const { id } = await tx.familyInvite.create({
      data: {
        family_id: invite.familyId,
        created_by: invite.profileId,
        token_hash: invite.tokenHash,
        expires_at: invite.expiresAt,
      },
      select: { id: true },
    });
    return id;
  }

  async revokeInvite(
    context: TransactionContext,
    familyId: string,
    inviteId: string,
    revokedAt: Date
  ): Promise<boolean> {
    const tx = context as unknown as Prisma.TransactionClient;
    // The row lock orders this against a claim of the same invite.
    const { count } = await tx.familyInvite.updateMany({
      where: {
        id: inviteId,
        family_id: familyId,
        used_at: null,
        revoked_at: null,
      },
      data: { revoked_at: revokedAt },
    });
    if (count === 1) return true;
    const existing = await tx.familyInvite.count({
      where: { id: inviteId, family_id: familyId },
    });
    return existing === 1;
  }

  async lockInviteByHash(
    context: TransactionContext,
    tokenHash: string
  ): Promise<ClaimableInvite | null> {
    const tx = context as unknown as Prisma.TransactionClient;
    // FOR UPDATE queues concurrent claims (and revocation) of the same token.
    const [row] = await tx.$queryRaw<
      {
        id: string;
        family_id: string;
        name: string;
        expires_at: Date;
        used_at: Date | null;
        revoked_at: Date | null;
      }[]
    >`
      SELECT i.id, i.family_id, f.name, i.expires_at, i.used_at, i.revoked_at
      FROM family_invites AS i
      JOIN families AS f ON f.id = i.family_id
      WHERE i.token_hash = ${tokenHash}
      FOR UPDATE OF i FOR KEY SHARE OF f
    `;
    return row
      ? {
          id: row.id,
          family: { id: row.family_id, name: row.name },
          expiresAt: row.expires_at,
          usedAt: row.used_at,
          revokedAt: row.revoked_at,
        }
      : null;
  }

  async joinAsMember(
    context: TransactionContext,
    familyId: string,
    profileId: string,
    joinedAt: Date
  ): Promise<boolean> {
    const tx = context as unknown as Prisma.TransactionClient;
    // A removed member rejoins as MEMBER. An active row is left untouched.
    const changed = await tx.$executeRaw`
      INSERT INTO family_members (family_id, user_id, role, status, joined_at)
      VALUES (${familyId}::uuid, ${profileId}::uuid, 'MEMBER', 'ACTIVE', ${joinedAt})
      ON CONFLICT (family_id, user_id) DO UPDATE
        SET role = 'MEMBER', status = 'ACTIVE', joined_at = EXCLUDED.joined_at
        WHERE family_members.status = 'INACTIVE'
    `;
    return changed === 1;
  }

  async markInviteUsed(
    context: TransactionContext,
    inviteId: string,
    usedAt: Date
  ): Promise<void> {
    const tx = context as unknown as Prisma.TransactionClient;
    await tx.familyInvite.update({
      where: { id: inviteId },
      data: { used_at: usedAt },
    });
  }

  async lockActiveMembers(
    context: TransactionContext,
    familyId: string
  ): Promise<ActiveMember[]> {
    const tx = context as unknown as Prisma.TransactionClient;
    // FOR UPDATE also waits for invite creation (FOR KEY SHARE) and new member rows.
    const locked = await tx.$queryRaw<unknown[]>`
      SELECT 1 FROM families WHERE id = ${familyId}::uuid FOR UPDATE
    `;
    if (locked.length === 0) return [];
    // A separate statement, so it reads the rows committed before the lock was granted.
    const members = await tx.familyMember.findMany({
      where: { family_id: familyId, status: "ACTIVE" },
      select: { user_id: true, role: true },
    });
    return members.map(({ user_id, role }) => ({ userId: user_id, role }));
  }

  async setRole(
    context: TransactionContext,
    familyId: string,
    profileId: string,
    role: FamilyRole
  ): Promise<void> {
    const tx = context as unknown as Prisma.TransactionClient;
    await tx.familyMember.update({
      where: { family_id_user_id: { family_id: familyId, user_id: profileId } },
      data: { role },
    });
  }

  async deactivate(
    context: TransactionContext,
    familyId: string,
    profileId: string
  ): Promise<void> {
    const tx = context as unknown as Prisma.TransactionClient;
    await tx.familyMember.update({
      where: { family_id_user_id: { family_id: familyId, user_id: profileId } },
      data: { status: "INACTIVE" },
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

  async findMembersForActiveMember(familyId: string, profileId: string) {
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
        profile: { select: { display_name: true } },
      },
    });
    // An authorized requester has an active row in this same result.
    if (members.length === 0) return null;
    return members.map(({ user_id, role, profile }) => ({
      userId: user_id,
      displayName: profile.display_name,
      role,
    }));
  }

  async listMemberChanges(
    familyId: string,
    after: SyncPosition | null,
    limit: number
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
        profile: { select: { display_name: true } },
      },
    });
    return rows.map((row) => ({
      id: row.user_id,
      updatedAt: row.updated_at,
      displayName: row.profile.display_name,
      role: row.role,
      // No left_at column yet: the change that made it INACTIVE is the removal.
      deletedAt: row.status === "ACTIVE" ? null : row.updated_at,
    }));
  }
}
