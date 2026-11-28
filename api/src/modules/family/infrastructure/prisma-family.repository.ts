import { Injectable } from "@nestjs/common";
import type { Prisma } from "@prisma/client";
import { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
import type { TransactionContext } from "../../../shared/transaction-runner.js";
import type {
  CreateFamilyCommand,
  FamilyManagementRepository,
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
  implements FamilyRepository, FamilyManagementRepository
{
  constructor(private readonly prisma: PrismaService) {}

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
}
