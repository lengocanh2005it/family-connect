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
import { Prisma } from "@prisma/client";
import { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
import {
  FamilyMemberRecord,
  LocationShareRepository,
  ShareRecord,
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
    recipients: raw.recipients.map((r) => r.recipient_user_id),
  };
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
  recipients: { select: { recipient_user_id: true } },
} as const;

@Injectable()
export class PrismaLocationShareRepository extends LocationShareRepository {
  constructor(private readonly prisma: PrismaService) {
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
    try {
      const raw = await (client as PrismaTx).locationShare.create({
        data: {
          id: data.id,
          family_id: data.familyId,
          owner_user_id: data.ownerUserId,
          command_id: data.commandId,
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
      // Prisma unique constraint violation → command_id already exists
      if (
        err instanceof Prisma.PrismaClientKnownRequestError &&
        err.code === "P2002"
      ) {
        throw new Error("COMMAND_ID_CONFLICT");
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
    const raw = await (client as PrismaTx).locationShare.update({
      where: { id: shareId },
      data: { state: "STOPPED", revoked_at: revokedAt },
      select: SHARE_SELECT,
    });
    return mapRecord(raw);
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
}
