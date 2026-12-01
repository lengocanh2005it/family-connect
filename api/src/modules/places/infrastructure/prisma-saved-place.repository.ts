import { Injectable } from "@nestjs/common";
import { Prisma } from "@prisma/client";
import { PrismaService } from "../../../infrastructure/prisma/prisma.service.js";
import type { TransactionContext } from "../../../shared/transaction-runner.js";
import {
  NewSavedPlace,
  SavedPlaceChanges,
  SavedPlaceRecord,
  SavedPlaceRepository,
  StoredPlace,
} from "../application/saved-place.repository.js";

const placeFields = {
  id: true,
  family_id: true,
  created_by: true,
  name: true,
  lat: true,
  lon: true,
  visibility: true,
  created_at: true,
  updated_at: true,
} as const;

type PlaceRow = Prisma.SavedPlaceGetPayload<{ select: typeof placeFields }>;

const toPlace = (row: PlaceRow): SavedPlaceRecord => ({
  id: row.id,
  familyId: row.family_id,
  createdBy: row.created_by,
  name: row.name,
  lat: row.lat,
  lon: row.lon,
  visibility: row.visibility,
  createdAt: row.created_at,
  updatedAt: row.updated_at,
});

const visibleTo = (familyId: string, viewerId: string) => ({
  family_id: familyId,
  OR: [{ visibility: "SHARED" as const }, { created_by: viewerId }],
});

@Injectable()
export class PrismaSavedPlaceRepository extends SavedPlaceRepository {
  constructor(private readonly prisma: PrismaService) {
    super();
  }

  async createOnce(place: NewSavedPlace): Promise<StoredPlace | null> {
    // INSERT ... ON CONFLICT DO NOTHING on both unique keys, then read by
    // requestId: found means created or replayed, missing means the name is taken.
    const { count } = await this.prisma.savedPlace.createMany({
      data: {
        family_id: place.familyId,
        created_by: place.createdBy,
        request_id: place.requestId,
        name: place.name,
        name_key: place.nameKey,
        lat: place.lat,
        lon: place.lon,
        visibility: place.visibility,
      },
      skipDuplicates: true,
    });
    const row = await this.prisma.savedPlace.findUnique({
      where: {
        created_by_request_id: {
          created_by: place.createdBy,
          request_id: place.requestId,
        },
      },
      select: placeFields,
    });
    return row && { place: toPlace(row), created: count === 1 };
  }

  async listVisible(familyId: string, viewerId: string) {
    const rows = await this.prisma.savedPlace.findMany({
      where: visibleTo(familyId, viewerId),
      orderBy: [{ created_at: "desc" }, { id: "desc" }],
      select: placeFields,
    });
    return rows.map(toPlace);
  }

  async findVisible(familyId: string, placeId: string, viewerId: string) {
    const row = await this.prisma.savedPlace.findFirst({
      where: { id: placeId, ...visibleTo(familyId, viewerId) },
      select: placeFields,
    });
    return row && toPlace(row);
  }

  async update(
    placeId: string,
    { nameKey, ...changes }: SavedPlaceChanges,
    transaction?: TransactionContext
  ) {
    const client = transaction
      ? (transaction as unknown as Prisma.TransactionClient)
      : this.prisma;
    try {
      const row = await client.savedPlace.update({
        where: { id: placeId },
        data: { ...changes, name_key: nameKey },
        select: placeFields,
      });
      return toPlace(row);
    } catch (error) {
      if (
        error instanceof Prisma.PrismaClientKnownRequestError &&
        error.code === "P2002"
      ) {
        return null;
      }
      throw error;
    }
  }

  async delete(placeId: string, transaction?: TransactionContext) {
    const client = transaction
      ? (transaction as unknown as Prisma.TransactionClient)
      : this.prisma;
    await client.savedPlace.deleteMany({ where: { id: placeId } });
  }
}
