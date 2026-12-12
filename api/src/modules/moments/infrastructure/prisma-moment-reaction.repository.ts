import { Injectable } from "@nestjs/common";
import { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
import {
  MomentReactionRepository,
  type SetReactionData,
} from "../application/moment-reaction.repository.js";
import {
  type ReactionSummary,
  summarizeReactions,
} from "../domain/reaction.js";

@Injectable()
export class PrismaMomentReactionRepository extends MomentReactionRepository {
  constructor(private readonly prisma: PrismaService) {
    super();
  }

  async set(data: SetReactionData): Promise<void> {
    // The primary key (moment_id, user_id) keeps one row per member: two
    // concurrent PUTs from the same member can never leave two rows.
    await this.prisma.momentReaction.upsert({
      where: {
        moment_id_user_id: { moment_id: data.momentId, user_id: data.userId },
      },
      create: {
        moment_id: data.momentId,
        user_id: data.userId,
        type: data.type,
        created_at: data.now,
        updated_at: data.now,
      },
      update: { type: data.type, updated_at: data.now },
    });
  }

  async remove(momentId: string, userId: string): Promise<void> {
    await this.prisma.momentReaction.deleteMany({
      where: { moment_id: momentId, user_id: userId },
    });
  }

  async summary(momentId: string, viewerId: string): Promise<ReactionSummary> {
    const rows = await this.prisma.momentReaction.findMany({
      where: { moment_id: momentId },
      select: { user_id: true, type: true },
    });
    return summarizeReactions(
      rows.map((r) => ({ userId: r.user_id, type: r.type })),
      viewerId
    );
  }
}
