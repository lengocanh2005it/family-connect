import { Injectable } from "@nestjs/common";
import type {
  Checkin as CheckinRow,
  Prisma,
  SavedPlace as SavedPlaceRow,
} from "@prisma/client";
import type { TransactionContext } from "../../../shared/transaction-runner.js";
import {
  SavedPlacesRepository,
  type Checkin,
  type CheckinInput,
  type PlaceIdentity,
  type PlaceInput,
  type PlaceScope,
  type SavedPlace,
} from "../application/saved-places.repository.js";
import { canViewPlace } from "../domain/saved-place.js";

const client = (tx: TransactionContext) =>
  tx as unknown as Prisma.TransactionClient;

function toPlace({
  id,
  family_id,
  created_by,
  name,
  description,
  lat,
  lon,
  radius,
  visibility,
  created_at,
}: SavedPlaceRow): SavedPlace {
  return {
    id,
    familyId: family_id,
    createdBy: created_by,
    name,
    description,
    lat,
    lon,
    radius,
    visibility,
    createdAt: created_at,
  };
}

function toCheckin({
  id,
  family_id,
  user_id,
  place_id,
  type,
  source,
  verification,
  created_at,
}: CheckinRow): Checkin {
  return {
    id,
    familyId: family_id,
    userId: user_id,
    placeId: place_id,
    type,
    source,
    verification,
    createdAt: created_at,
  };
}

function toVisibleCheckin(
  row: CheckinRow & { place: Pick<SavedPlaceRow, "created_by" | "visibility"> },
  viewerId: string
): Checkin {
  const event = toCheckin(row);
  if (
    !canViewPlace(
      { createdBy: row.place.created_by, visibility: row.place.visibility },
      viewerId
    )
  ) {
    event.placeId = null;
  }
  return event;
}

@Injectable()
export class PrismaSavedPlacesRepository extends SavedPlacesRepository {
  async list(tx: TransactionContext, scope: PlaceScope) {
    const places = await client(tx).savedPlace.findMany({
      where: {
        family_id: scope.familyId,
        deleted_at: null,
        OR: [{ visibility: "SHARED" }, { created_by: scope.userId }],
      },
      orderBy: [{ created_at: "desc" }, { id: "desc" }],
    });
    return places.map(toPlace);
  }

  async find(tx: TransactionContext, scope: PlaceScope, id: string) {
    const row = await client(tx).savedPlace.findFirst({
      where: { family_id: scope.familyId, id, deleted_at: null },
    });
    return row && toPlace(row);
  }

  async hasDuplicate(
    tx: TransactionContext,
    scope: PlaceScope,
    place: PlaceIdentity,
    exceptId?: string
  ) {
    const row = await client(tx).savedPlace.findFirst({
      where: {
        family_id: scope.familyId,
        deleted_at: null,
        visibility: place.visibility,
        ...(place.visibility === "PRIVATE" && { created_by: scope.userId }),
        ...(exceptId && { id: { not: exceptId } }),
        lat: place.lat,
        lon: place.lon,
        // PostgreSQL ILIKE treats these characters as wildcards unless escaped.
        name: {
          equals: place.name.replace(/[\\%_]/g, "\\$&"),
          mode: "insensitive",
        },
      },
      select: { id: true },
    });
    return row !== null;
  }

  async create(tx: TransactionContext, scope: PlaceScope, input: PlaceInput) {
    return toPlace(
      await client(tx).savedPlace.create({
        data: { ...input, family_id: scope.familyId, created_by: scope.userId },
      })
    );
  }

  async update(tx: TransactionContext, id: string, input: Partial<PlaceInput>) {
    return toPlace(
      await client(tx).savedPlace.update({ where: { id }, data: input })
    );
  }

  async remove(tx: TransactionContext, id: string) {
    // Keep the place reference and audience for historical check-ins and replays.
    await client(tx).savedPlace.update({
      where: { id },
      data: { deleted_at: new Date() },
    });
  }

  async findCheckin(
    tx: TransactionContext,
    scope: PlaceScope,
    requestId: string
  ) {
    const row = await client(tx).checkin.findUnique({
      where: {
        family_id_user_id_request_id: {
          family_id: scope.familyId,
          user_id: scope.userId,
          request_id: requestId,
        },
      },
      include: { place: { select: { created_by: true, visibility: true } } },
    });
    return (
      row && {
        event: toVisibleCheckin(row, scope.userId),
        originalPlaceId: row.place_id,
      }
    );
  }

  async createCheckin(
    tx: TransactionContext,
    scope: PlaceScope,
    input: CheckinInput,
    verification: Checkin["verification"],
    isPrivate: boolean
  ) {
    return toCheckin(
      await client(tx).checkin.create({
        data: {
          family_id: scope.familyId,
          user_id: scope.userId,
          place_id: input.placeId,
          request_id: input.requestId,
          type: input.type,
          source: "MANUAL",
          verification,
          private: isPrivate,
        },
      })
    );
  }

  async timeline(
    tx: TransactionContext,
    scope: PlaceScope,
    cursor: string | undefined,
    take: number
  ) {
    const where: Prisma.CheckinWhereInput = {
      family_id: scope.familyId,
      OR: [
        { user_id: scope.userId },
        { private: false, place: { visibility: "SHARED" } },
      ],
    };
    if (
      cursor &&
      !(await client(tx).checkin.findFirst({
        where: { AND: [where, { id: cursor }] },
        select: { id: true },
      }))
    ) {
      return null;
    }
    const rows = await client(tx).checkin.findMany({
      where,
      take,
      orderBy: [{ created_at: "desc" }, { id: "desc" }],
      ...(cursor && { cursor: { id: cursor }, skip: 1 }),
      include: { place: { select: { created_by: true, visibility: true } } },
    });
    return rows.map((row) => toVisibleCheckin(row, scope.userId));
  }
}
