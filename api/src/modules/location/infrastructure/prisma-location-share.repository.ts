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
import { createHash } from "node:crypto";
import { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
import { Clock } from "../../../shared/clock.js";
import { GoneError } from "../../../shared/domain-error.js";
import {
  FamilyMemberRecord,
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

type UniqueViolationCause = { constraint?: { index?: string } };

function legacyCommandId(ownerUserId: string, commandId: string): string {
  return createHash("sha256")
    .update(`${ownerUserId}\0${commandId}`)
    .digest("hex");
}

function commandIdConstraint(err: unknown): "legacy" | "owner" | null {
  if (
    !(err instanceof Prisma.PrismaClientKnownRequestError) ||
    err.code !== "P2002"
  )
    return null;
  const target = err.meta?.["target"];
  if (Array.isArray(target)) {
    if (target.includes("owner_command_id")) return "owner";
    if (target.includes("command_id")) return "legacy";
  }
  // With the pg driver adapter, Prisma reports the violated index, not `target`.
  const adapterError = err.meta?.["driverAdapterError"] as
    { cause?: UniqueViolationCause } | undefined;
  const index = adapterError?.cause?.constraint?.index;
  if (index === "location_shares_command_id_key") return "legacy";
  if (index === "location_shares_owner_user_id_owner_command_id_key") {
    return "owner";
  }
  return null;
}

function mapRecord(raw: {
  id: string;
  family_id: string;
  owner_user_id: string;
  state: string;
  visibility_mode: string;
  command_id: string;
  owner_command_id: string | null;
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
    commandId: raw.owner_command_id ?? raw.command_id,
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

const SHARE_SELECT = {
  id: true,
  family_id: true,
  owner_user_id: true,
  state: true,
  visibility_mode: true,
  command_id: true,
  owner_command_id: true,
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
  private readonly ownerScopedCommandIds =
    process.env.OWNER_SCOPED_COMMAND_IDS === "true";

  constructor(
    private readonly prisma: PrismaService,
    private readonly clock: Clock
  ) {
    super();
  }

  async findByCommandId(
    ownerUserId: string,
    commandId: string
  ): Promise<ShareRecord | null> {
    const raw = this.ownerScopedCommandIds
      ? await this.prisma.locationShare.findFirst({
          where: {
            owner_user_id: ownerUserId,
            OR: [{ owner_command_id: commandId }, { command_id: commandId }],
          },
          select: SHARE_SELECT,
        })
      : await this.prisma.locationShare.findUnique({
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
    const client = asTx(tx, this.prisma);
    const insert = (legacyCommandId: string) =>
      (client as PrismaTx).locationShare.create({
        data: {
          id: data.id,
          family_id: data.familyId,
          owner_user_id: data.ownerUserId,
          command_id: legacyCommandId,
          owner_command_id: this.ownerScopedCommandIds ? data.commandId : null,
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
    try {
      return mapRecord(await insert(data.commandId));
    } catch (err: unknown) {
      const constraint = commandIdConstraint(err);
      if (constraint === "legacy") {
        if (!this.ownerScopedCommandIds) {
          throw new Error("COMMAND_ID_CONFLICT");
        }
        try {
          return mapRecord(
            await insert(legacyCommandId(data.ownerUserId, data.commandId))
          );
        } catch (retryError: unknown) {
          if (commandIdConstraint(retryError)) {
            throw new Error("COMMAND_ID_CONFLICT");
          }
          throw retryError;
        }
      }
      if (constraint === "owner") throw new Error("COMMAND_ID_CONFLICT");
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

  async listActiveFamilyMembers(
    familyId: string
  ): Promise<FamilyMemberRecord[]> {
    const rows = await this.prisma.familyMember.findMany({
      where: { family_id: familyId, status: "ACTIVE" },
      select: { user_id: true },
    });
    return rows.map((r) => ({ userId: r.user_id }));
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
    callerId: string
  ): Promise<ShareWithSample[]> {
    // Fetch all ACTIVE shares for the family where the caller is allowed to see.
    const rows = await this.prisma.locationShare.findMany({
      where: {
        family_id: familyId,
        state: "ACTIVE",
        OR: [
          { visibility_mode: "FAMILY" },
          {
            visibility_mode: "RECIPIENTS",
            recipients: { some: { recipient_user_id: callerId } },
          },
        ],
      },
      select: {
        ...SHARE_SELECT,
        // Fetch the most recent sample for this share using the `samples` relation name
        samples: {
          orderBy: { seq: "desc" },
          take: 1,
          select: SAMPLE_SELECT,
        },
      },
    });

    return rows.map((row) => {
      const { samples, ...shareRaw } = row;
      const latestRaw = samples[0] ?? null;
      return {
        share: mapRecord(shareRaw),
        latestSample: latestRaw ? mapSampleRecord(latestRaw) : null,
      };
    });
  }
}
