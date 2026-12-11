import { Injectable } from "@nestjs/common";
import { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
import { ActiveMembershipReader } from "../application/active-membership.reader.js";

@Injectable()
export class PrismaActiveMembershipReader extends ActiveMembershipReader {
  constructor(private readonly prisma: PrismaService) {
    super();
  }

  async activeSince(familyId: string, profileId: string): Promise<Date | null> {
    const membership = await this.prisma.familyMember.findFirst({
      where: { family_id: familyId, user_id: profileId, status: "ACTIVE" },
      select: { active_since: true },
    });
    return membership?.active_since ?? null;
  }
}
