import { Injectable } from "@nestjs/common";
import { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
import {
  FamilyRepository,
  FamilySummary,
} from "../application/family.repository.js";

@Injectable()
export class PrismaFamilyRepository implements FamilyRepository {
  constructor(private readonly prisma: PrismaService) {}

  findForActiveMember(
    familyId: string,
    profileId: string
  ): Promise<FamilySummary | null> {
    return this.prisma.family.findFirst({
      where: {
        id: familyId,
        family_members: {
          some: { user_id: profileId, status: "ACTIVE" },
        },
      },
      select: { id: true, name: true },
    });
  }
}
