import { Injectable } from "@nestjs/common";
import type { Prisma } from "@prisma/client";
import { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
import type { TransactionContext } from "../../../shared/transaction-runner.js";
import {
  CheckinRecord,
  CheckinRepository,
  NewCheckin,
  CheckinWithPlace,
  TimelinePosition,
} from "../application/checkin.repository.js";

const checkinFields = {
  id: true,
  family_id: true,
  user_id: true,
  place_id: true,
  request_id: true,
  type: true,
  source: true,
  verification: true,
  created_at: true,
} as const;

type CheckinRow = Prisma.CheckinGetPayload<{ select: typeof checkinFields }>;

const toCheckin = (row: CheckinRow): CheckinRecord => ({
  id: row.id,
  familyId: row.family_id,
  userId: row.user_id,
  placeId: row.place_id,
  requestId: row.request_id,
  type: row.type,
  source: row.source,
  verification: row.verification,
  createdAt: row.created_at,
});

const tx = (transaction: TransactionContext) =>
  transaction as unknown as Prisma.TransactionClient;

@Injectable()
export class PrismaCheckinRepository extends CheckinRepository {
  constructor(private readonly prisma: PrismaService) {
    super();
  }

  async lockMember(
    familyId: string,
    userId: string,
    transaction: TransactionContext
  ): Promise<void> {
    // Released when the transaction ends.
    const key = `checkin:${familyId}:${userId}`;
    await tx(transaction)
      .$executeRaw`SELECT pg_advisory_xact_lock(hashtextextended(${key}, 0))`;
  }

  async findByRequest(
    userId: string,
    requestId: string,
    transaction: TransactionContext
  ) {
    const row = await tx(transaction).checkin.findUnique({
      where: { user_id_request_id: { user_id: userId, request_id: requestId } },
      select: checkinFields,
    });
    return row && toCheckin(row);
  }

  async findLatest(
    familyId: string,
    userId: string,
    transaction: TransactionContext
  ) {
    const row = await tx(transaction).checkin.findFirst({
      where: { family_id: familyId, user_id: userId },
      orderBy: [{ created_at: "desc" }, { id: "desc" }],
      select: checkinFields,
    });
    return row && toCheckin(row);
  }

  async insert(checkin: NewCheckin, transaction: TransactionContext) {
    const row = await tx(transaction).checkin.create({
      data: {
        family_id: checkin.familyId,
        user_id: checkin.userId,
        place_id: checkin.placeId,
        request_id: checkin.requestId,
        type: checkin.type,
        source: "MANUAL",
        verification: checkin.verification,
      },
      select: checkinFields,
    });
    return toCheckin(row);
  }

  async listVisible(
    familyId: string,
    viewerId: string,
    before: TimelinePosition | null,
    limit: number
  ): Promise<CheckinWithPlace[]> {
    const rows = await this.prisma.checkin.findMany({
      where: {
        family_id: familyId,
        // Same rule as the places list: SHARED, or the viewer's own place.
        place: {
          family_id: familyId,
          OR: [{ visibility: "SHARED" }, { created_by: viewerId }],
        },
        ...(before && {
          OR: [
            { created_at: { lt: before.createdAt } },
            { created_at: before.createdAt, id: { lt: before.id } },
          ],
        }),
      },
      orderBy: [{ created_at: "desc" }, { id: "desc" }],
      take: limit,
      select: { ...checkinFields, place: { select: { name: true } } },
    });
    return rows.map(({ place, ...row }) => ({
      ...toCheckin(row),
      placeName: place.name,
    }));
  }

  async idsAtPlace(placeId: string, transaction: TransactionContext) {
    const rows = await tx(transaction).checkin.findMany({
      where: { place_id: placeId },
      select: { id: true },
    });
    return rows.map(({ id }) => id);
  }
}
