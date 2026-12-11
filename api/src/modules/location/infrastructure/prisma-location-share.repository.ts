/**
 * PrismaLocationShareRepository – infrastructure adapter.
 *
 * Layer: infrastructure  (may import Prisma; must NOT import presentation)
 *
 * Idempotency strategy for create():
 *   We use a try/catch on the unique-constraint violation from Prisma
 *   (error code P2002) and re-throw as Error("COMMAND_ID_CONFLICT") so the
 *   use-case can re-fetch and return the existing record.  This keeps the
 *   use-case free of Prisma types.
 */

import { Injectable } from "@nestjs/common";
import { Prisma, type LocationShareState } from "@prisma/client";
import { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
import { Clock } from "../../../shared/clock.js";
import { GoneError } from "../../../shared/domain-error.js";
import {
  LocationShareRepository,
  SampleRecord,
  ShareRecord,
  ShareWithSample,
} from "../application/location-share.repository.js";
import type { TransactionContext } from "../../../shared/transaction-runner.js";

/** Prisma client type exposed by PrismaTransactionRunner (opaque, cast here). */
type PrismaTx = Prisma.TransactionClient;

function asTx(
  tx: TransactionContext | undefined,
  fallback: PrismaService
): PrismaTx {
  if (tx) return tx as unknown as PrismaTx;
  return fallback as unknown as PrismaTx;
}

function mapRecord(raw: {
  id: string;
  family_id: string;
  owner_user_id: string;
  state: string;
  visibility_mode: string;
  command_id: string;
  started_at: Date;
  expires_at: Date;
  revoked_at: Date | null;
  last_seq: number;
  recipients: { recipient_user_id: string }[];
}): ShareRecord {
  return {
    id: raw.id,
    familyId: raw.family_id,
    ownerUserId: raw.owner_user_id,
    state: raw.state,
    visibilityMode: raw.visibility_mode,
    commandId: raw.command_id,
    startedAt: raw.started_at,
    expiresAt: raw.expires_at,
    revokedAt: raw.revoked_at,
    lastSeq: raw.last_seq,
    recipients: raw.recipients.map((r) => r.recipient_user_id),
  };
}

function mapSampleRecord(raw: {
  id: string;
  share_id: string;
  client_sample_id: string;
  seq: number;
  lat: number;
  lon: number;
  accuracy_m: number;
  captured_at: Date;
  received_at: Date;
  battery_pct: number | null;
}): SampleRecord {
  return {
    id: raw.id,
    shareId: raw.share_id,
    clientSampleId: raw.client_sample_id,
    seq: raw.seq,
    lat: raw.lat,
    lon: raw.lon,
    accuracyM: raw.accuracy_m,
    capturedAt: raw.captured_at,
    receivedAt: raw.received_at,
    batteryPct: raw.battery_pct,
  };
}

/**
 * True when a P2002 names the `command_id` unique index. Prisma sets
 * `meta.target` only without a driver adapter; with `@prisma/adapter-pg` the
 * index name is in `meta.driverAdapterError.cause.constraint.index` instead.
 */
function isCommandIdViolation(meta: Record<string, unknown> | undefined) {
  const target = meta?.["target"];
  if (Array.isArray(target) && target.includes("command_id")) return true;
  const adapterError = meta?.["driverAdapterError"] as
    { cause?: { constraint?: { index?: unknown } } } | undefined;
  return (
    adapterError?.cause?.constraint?.index === "location_shares_command_id_key"
  );
}

const SHARE_SELECT = {
  id: true,
  family_id: true,
  owner_user_id: true,
  state: true,
  visibility_mode: true,
  command_id: true,
  started_at: true,
  expires_at: true,
  revoked_at: true,
  last_seq: true,
  recipients: { select: { recipient_user_id: true } },
} as const;

const SAMPLE_SELECT = {
  id: true,
  share_id: true,
  client_sample_id: true,
  seq: true,
  lat: true,
  lon: true,
  accuracy_m: true,
  captured_at: true,
  received_at: true,
  battery_pct: true,
} as const;

@Injectable()
export class PrismaLocationShareRepository extends LocationShareRepository {
  constructor(
    private readonly prisma: PrismaService,
    private readonly clock: Clock
  ) {
    super();
  }

  async findByCommandId(commandId: string): Promise<ShareRecord | null> {
    const raw = await this.prisma.locationShare.findUnique({
      where: { command_id: commandId },
      select: SHARE_SELECT,
    });
    return raw ? mapRecord(raw) : null;
  }

  async findById(id: string): Promise<ShareRecord | null> {
    const raw = await this.prisma.locationShare.findUnique({
      where: { id },
      select: SHARE_SELECT,
    });
    return raw ? mapRecord(raw) : null;
  }

  async findByIdForUpdate(
    id: string,
    tx: TransactionContext
  ): Promise<ShareRecord | null> {
    const client = asTx(tx, this.prisma);
    await client.$queryRaw`SELECT id FROM location_shares WHERE id = ${id}::uuid FOR UPDATE`;
    const raw = await client.locationShare.findUnique({
      where: { id },
      select: SHARE_SELECT,
    });
    return raw ? mapRecord(raw) : null;
  }

  async create(
    data: {
      id: string;
      familyId: string;
      ownerUserId: string;
      commandId: string;
      expiresAt: Date;
      startedAt: Date;
      visibilityMode: "FAMILY" | "RECIPIENTS";
      recipients: string[];
    },
    tx?: TransactionContext
  ): Promise<ShareRecord> {
    if (!tx) {
      return this.prisma.$transaction((transaction) =>
        this.create(data, transaction as unknown as TransactionContext)
      );
    }
    const client = asTx(tx, this.prisma);
    await client.$queryRaw`SELECT id FROM profiles WHERE id = ${data.ownerUserId}::uuid FOR UPDATE`;
    try {
      const raw = await (client as PrismaTx).locationShare.create({
        data: {
          id: data.id,
          family_id: data.familyId,
          owner_user_id: data.ownerUserId,
          command_id: data.commandId,
          // Expand phase (#261): dual-write the owner-scoped key. The legacy
          // global command_id stays the lookup key until the contract phase.
          owner_command_id: data.commandId,
          expires_at: data.expiresAt,
          started_at: data.startedAt,
          visibility_mode: data.visibilityMode,
          recipients:
            data.visibilityMode === "RECIPIENTS"
              ? {
                  create: data.recipients.map((userId) => ({
                    recipient_user_id: userId,
                  })),
                }
              : undefined,
        },
        select: SHARE_SELECT,
      });
      return mapRecord(raw);
    } catch (err: unknown) {
      if (
        err instanceof Prisma.PrismaClientKnownRequestError &&
        err.code === "P2002"
      ) {
        if (isCommandIdViolation(err.meta)) {
          throw new Error("COMMAND_ID_CONFLICT");
        }
      }
      throw err;
    }
  }

  async stop(
    shareId: string,
    revokedAt: Date,
    tx?: TransactionContext
  ): Promise<ShareRecord> {
    const client = asTx(tx, this.prisma);
    const { count } = await (client as PrismaTx).locationShare.updateMany({
      where: { id: shareId, state: "ACTIVE" },
      data: { state: "STOPPED", revoked_at: revokedAt },
    });

    if (count === 0) {
      const current = await (
        client as PrismaTx
      ).locationShare.findUniqueOrThrow({
        where: { id: shareId },
        select: SHARE_SELECT,
      });
      return mapRecord(current);
    }

    const updated = await (client as PrismaTx).locationShare.findUniqueOrThrow({
      where: { id: shareId },
      select: SHARE_SELECT,
    });
    return mapRecord(updated);
  }

  async updateRecipients(
    data: {
      shareId: string;
      visibilityMode: "FAMILY" | "RECIPIENTS";
      recipients?: string[];
    },
    tx?: TransactionContext
  ): Promise<ShareRecord> {
    const client = asTx(tx, this.prisma);

    await client.locationShare.update({
      where: { id: data.shareId },
      data: { visibility_mode: data.visibilityMode },
    });

    if (data.visibilityMode === "FAMILY") {
      await client.locationShareRecipient.deleteMany({
        where: { share_id: data.shareId },
      });
    } else if (data.recipients !== undefined) {
      await client.locationShareRecipient.deleteMany({
        where: {
          share_id: data.shareId,
          recipient_user_id: { notIn: data.recipients },
        },
      });
      await client.locationShareRecipient.createMany({
        data: data.recipients.map((userId) => ({
          share_id: data.shareId,
          recipient_user_id: userId,
        })),
        skipDuplicates: true,
      });
    }

    const updated = await client.locationShare.findUniqueOrThrow({
      where: { id: data.shareId },
      select: SHARE_SELECT,
    });
    return mapRecord(updated);
  }

  // ── Sample methods (W1-T7) ────────────────────────────────────────────────

  async upsertSample(data: {
    id: string;
    shareId: string;
    clientSampleId: string;
    seq: number;
    lat: number;
    lon: number;
    accuracyM: number;
    capturedAt: Date;
    receivedAt: Date;
    batteryPct?: number;
  }): Promise<SampleRecord | null> {
    return this.prisma.$transaction(
      async (tx) => {
        // Serialize writers and recheck consent after any concurrent stop finishes.
        const [share] = await tx.$queryRaw<
          {
            last_seq: number;
            state: LocationShareState;
            expires_at: Date;
            revoked_at: Date | null;
          }[]
        >`
        SELECT last_seq, state::text AS state, expires_at, revoked_at
        FROM location_shares
        WHERE id = ${data.shareId}::uuid
        FOR NO KEY UPDATE
      `;
        if (!share) return null;
        if (share.state === "STOPPED" || share.revoked_at) {
          throw new GoneError("Share has been revoked");
        }
        if (share.state === "EXPIRED" || this.clock.now() >= share.expires_at) {
          throw new GoneError("Share has expired");
        }

        const existing = await tx.locationSample.findUnique({
          where: {
            share_id_client_sample_id: {
              share_id: data.shareId,
              client_sample_id: data.clientSampleId,
            },
          },
          select: SAMPLE_SELECT,
        });
        if (existing) return mapSampleRecord(existing);
        if (data.seq <= share.last_seq) return null;

        const raw = await tx.locationSample.create({
          data: {
            id: data.id,
            share_id: data.shareId,
            client_sample_id: data.clientSampleId,
            seq: data.seq,
            lat: data.lat,
            lon: data.lon,
            accuracy_m: data.accuracyM,
            captured_at: data.capturedAt,
            received_at: data.receivedAt,
            battery_pct: data.batteryPct ?? null,
          },
          select: SAMPLE_SELECT,
        });

        await tx.locationShare.update({
          where: { id: data.shareId },
          data: { last_seq: data.seq },
        });

        return mapSampleRecord(raw);
      },
      { isolationLevel: "ReadCommitted" }
    );
  }

  async listFamilySharesForRecipient(
    familyId: string,
    callerId: string,
    now: Date
  ): Promise<ShareWithSample[]> {
    // Read both sets from the same snapshot so a concurrent stop cannot appear
    // as both an active and an ended share in one response.
    const [active, ended] = await this.prisma.$transaction(
      [
        this.prisma.locationShare.findMany({
          where: {
            family_id: familyId,
            state: "ACTIVE",
            revoked_at: null,
            expires_at: { gt: now },
            owner: {
              family_members: {
                some: { family_id: familyId, status: "ACTIVE" },
              },
            },
            OR: [
              { owner_user_id: callerId },
              { visibility_mode: "FAMILY" },
              {
                visibility_mode: "RECIPIENTS",
                recipients: { some: { recipient_user_id: callerId } },
              },
            ],
          },
          select: {
            ...SHARE_SELECT,
            owner: {
              select: {
                family_members: {
                  where: { family_id: familyId },
                  select: {
                    status_text: true,
                    status_emoji: true,
                    status_expires_at: true,
                  },
                  take: 1,
                },
              },
            },
            samples: {
              orderBy: { seq: "desc" },
              take: 1,
              select: SAMPLE_SELECT,
            },
          },
        }),
        this.prisma.$queryRaw<
          (Omit<
            Prisma.LocationShareGetPayload<{ select: typeof SHARE_SELECT }>,
            "recipients"
          > & {
            recipient_ids: string[];
            quick_status_text: string | null;
            quick_status_emoji: string | null;
            quick_status_expires_at: Date | null;
          })[]
        >`
          WITH preferred_share AS (
            SELECT DISTINCT ON (s.owner_user_id) s.id,
                   (s.state = 'ACTIVE' AND s.revoked_at IS NULL
                     AND s.expires_at > ${now}) AS active
            FROM location_shares s
            WHERE s.family_id = ${familyId}::uuid
              AND EXISTS (
                SELECT 1 FROM family_members m
                WHERE m.family_id = s.family_id AND m.user_id = s.owner_user_id
                  AND m.status = 'ACTIVE'
              )
              AND (
                s.owner_user_id = ${callerId}::uuid
                OR s.visibility_mode = 'FAMILY'
                OR (s.visibility_mode = 'RECIPIENTS' AND EXISTS (
                  SELECT 1
                  FROM location_share_recipients r
                  WHERE r.share_id = s.id AND r.recipient_user_id = ${callerId}::uuid
                ))
              )
            ORDER BY s.owner_user_id, active DESC,
                     s.started_at DESC, s.id DESC
          )
          SELECT s.*, ARRAY(
            SELECT r.recipient_user_id
            FROM location_share_recipients r
            WHERE r.share_id = s.id
          ) AS recipient_ids,
          qm.status_text AS quick_status_text,
          qm.status_emoji AS quick_status_emoji,
          qm.status_expires_at AS quick_status_expires_at
          FROM preferred_share p
          JOIN location_shares s ON s.id = p.id
          LEFT JOIN family_members qm
            ON qm.family_id = s.family_id AND qm.user_id = s.owner_user_id
          WHERE NOT p.active
        `,
      ],
      { isolationLevel: "RepeatableRead" }
    );

    return [
      ...active.map(({ samples, owner, ...share }) => ({
        share: mapRecord(share),
        latestSample: samples[0] ? mapSampleRecord(samples[0]) : null,
        quickStatus: owner.family_members[0]
          ? {
              statusText: owner.family_members[0].status_text,
              statusEmoji: owner.family_members[0].status_emoji,
              statusExpiresAt: owner.family_members[0].status_expires_at,
            }
          : null,
      })),
      ...ended.map(
        ({
          recipient_ids,
          quick_status_text,
          quick_status_emoji,
          quick_status_expires_at,
          ...share
        }) => ({
          share: mapRecord({
            ...share,
            recipients: recipient_ids.map((recipient_user_id) => ({
              recipient_user_id,
            })),
          }),
          latestSample: null,
          quickStatus: {
            statusText: quick_status_text,
            statusEmoji: quick_status_emoji,
            statusExpiresAt: quick_status_expires_at,
          },
        })
      ),
    ].sort(
      (a, b) =>
        b.share.startedAt.getTime() - a.share.startedAt.getTime() ||
        b.share.id.localeCompare(a.share.id)
    );
  }

  async revokeActiveSharesForMember(
    tx: TransactionContext,
    familyId: string,
    ownerUserId: string,
    revokedAt: Date
  ): Promise<void> {
    await asTx(tx, this.prisma).locationShare.updateMany({
      where: {
        family_id: familyId,
        owner_user_id: ownerUserId,
        state: "ACTIVE",
        revoked_at: null,
      },
      data: { state: "STOPPED", revoked_at: revokedAt },
    });
  }

  async removeMemberFromRecipients(
    tx: TransactionContext,
    familyId: string,
    recipientUserId: string
  ): Promise<void> {
    await asTx(tx, this.prisma).locationShareRecipient.deleteMany({
      where: {
        recipient_user_id: recipientUserId,
        share: { family_id: familyId },
      },
    });
  }

  async expireDueShares(now: Date, limit: number): Promise<number> {
    const ids = await this.prisma.locationShare.findMany({
      where: { state: "ACTIVE", expires_at: { lte: now } },
      select: { id: true },
      take: limit,
    });
    if (ids.length === 0) return 0;
    const { count } = await this.prisma.locationShare.updateMany({
      where: {
        id: { in: ids.map((share) => share.id) },
        state: "ACTIVE",
        expires_at: { lte: now },
      },
      data: { state: "EXPIRED" },
    });
    return count;
  }

  async deleteSamplesReceivedBefore(
    receivedBefore: Date,
    limit: number
  ): Promise<number> {
    const rows = await this.prisma.locationSample.findMany({
      where: { received_at: { lt: receivedBefore } },
      select: { id: true },
      take: limit,
    });
    if (rows.length === 0) return 0;
    const { count } = await this.prisma.locationSample.deleteMany({
      where: {
        id: { in: rows.map((sample) => sample.id) },
        received_at: { lt: receivedBefore },
      },
    });
    return count;
  }
}
