import { Injectable } from "@nestjs/common";
import { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
import { ReactionRepository } from "../application/reaction.repository.js";
import type { ReactionType } from "../domain/reaction.js";

@Injectable()
export class PrismaReactionRepository extends ReactionRepository {
  constructor(private readonly prisma: PrismaService) {
    super();
  }

  async set(momentId: string, userId: string, type: ReactionType, at: Date) {
    // One statement, so two concurrent calls never race to insert twice:
    // the second waits on the primary key and turns into an update.
    await this.prisma.$executeRaw`
      INSERT INTO "moment_reactions"
        ("moment_id", "user_id", "reaction_type", "created_at", "updated_at")
      VALUES
        (${momentId}::uuid, ${userId}::uuid, ${type}::"ReactionType", ${at}, ${at})
      ON CONFLICT ("moment_id", "user_id") DO UPDATE
        SET "reaction_type" = EXCLUDED."reaction_type",
            "updated_at" = EXCLUDED."updated_at"
        WHERE "moment_reactions"."reaction_type" <> EXCLUDED."reaction_type"`;
  }

  async remove(momentId: string, userId: string) {
    await this.prisma.momentReaction.deleteMany({
      where: { moment_id: momentId, user_id: userId },
    });
  }
}
