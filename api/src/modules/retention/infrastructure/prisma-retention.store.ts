import { Injectable } from "@nestjs/common";
import { Prisma } from "@prisma/client";
import { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
import {
  RetentionStore,
  type RetentionRule,
} from "../application/retention.ports.js";

type Target = { table: Prisma.Sql; old: (cutoff: Date) => Prisma.Sql };

// Fixed SQL per rule: only the cutoff and the batch size are parameters.
// Foreign keys cascade: a share takes its samples and recipients, a session
// its refresh tokens.
const TARGETS: Record<RetentionRule, Target> = {
  "location-samples": {
    table: Prisma.raw("location_samples"),
    old: (cutoff) => Prisma.sql`received_at < ${cutoff}`,
  },
  "location-shares": {
    table: Prisma.raw("location_shares"),
    old: (cutoff) =>
      Prisma.sql`(revoked_at < ${cutoff} OR expires_at < ${cutoff})`,
  },
  "family-invites": {
    table: Prisma.raw("family_invites"),
    old: (cutoff) =>
      Prisma.sql`(expires_at < ${cutoff} OR used_at < ${cutoff} OR revoked_at < ${cutoff})`,
  },
  "auth-sessions": {
    table: Prisma.raw("auth_sessions"),
    old: (cutoff) =>
      Prisma.sql`(ended_at < ${cutoff} OR expires_at < ${cutoff})`,
  },
  "notification-tombstones": {
    table: Prisma.raw("notifications"),
    // Only soft deletes. Rows hidden because the recipient left the family
    // come back if they rejoin, so they are kept.
    old: (cutoff) =>
      Prisma.sql`(deleted_at IS NOT NULL AND updated_at < ${cutoff})`,
  },
};

/**
 * Retention owns no tables; it deletes other modules' expired rows by rule.
 * Kept in one adapter so every retention query can be reviewed in one place.
 */
@Injectable()
export class PrismaRetentionStore extends RetentionStore {
  constructor(private readonly prisma: PrismaService) {
    super();
  }

  async count(rule: RetentionRule, cutoff: Date): Promise<number> {
    const { table, old } = TARGETS[rule];
    const [row] = await this.prisma.$queryRaw<{ n: number }[]>`
      SELECT count(*)::int AS n FROM ${table} WHERE ${old(cutoff)}
    `;
    return row?.n ?? 0;
  }

  async deleteBatch(
    rule: RetentionRule,
    cutoff: Date,
    limit: number
  ): Promise<number> {
    const { table, old } = TARGETS[rule];
    return this.prisma.$executeRaw`
      DELETE FROM ${table} WHERE id IN (
        SELECT id FROM ${table} WHERE ${old(cutoff)} LIMIT ${limit}
      )
    `;
  }
}
