import { ApiProperty, ApiPropertyOptional } from "@nestjs/swagger";
import { Type } from "class-transformer";
import { IsInt, IsOptional, IsString, Max, Min } from "class-validator";
import {
  DEFAULT_SYNC_LIMIT,
  MAX_SYNC_LIMIT,
  type SyncPage,
} from "./sync-cursor.js";

/** Query of every `.../changes` sync route (docs/contracts/sync.md). */
export class SyncQueryDto {
  @ApiPropertyOptional({
    description:
      "Opaque `nextCursor` from the previous call on this same route. Omit for a full snapshot. Never parse or build it on the client.",
  })
  @IsOptional()
  @IsString()
  since?: string;

  @ApiPropertyOptional({
    description: "Maximum number of changes plus tombstones in this page.",
    minimum: 1,
    maximum: MAX_SYNC_LIMIT,
    default: DEFAULT_SYNC_LIMIT,
  })
  @IsOptional()
  @Type(() => Number)
  @IsInt()
  @Min(1)
  @Max(MAX_SYNC_LIMIT)
  limit?: number;
}

/** A row the client must delete from its cache. */
export class SyncTombstoneDto {
  @ApiProperty({
    description: "ID of the removed item, in the same ID space as `changes`.",
    format: "uuid",
  })
  id!: string;

  @ApiProperty({
    description: "When the item was removed (ISO-8601).",
    format: "date-time",
  })
  deletedAt!: string;
}

/** Fields every sync page has next to its typed `changes`. */
export class SyncPageDto {
  @ApiProperty({
    type: [SyncTombstoneDto],
    description:
      "Items to delete locally. Empty on the first page of a snapshot (no `since`).",
  })
  tombstones!: SyncTombstoneDto[];

  @ApiProperty({
    description:
      "Store it and send it as `since` next time. Always present, also when nothing changed.",
  })
  nextCursor!: string;

  @ApiProperty({
    description: "True when more changes are waiting: call again right away.",
  })
  hasMore!: boolean;
}

/** Splits a page into upserts (`changes`) and `tombstones`. */
export function toSyncPageDto<
  T extends { id: string; deletedAt: Date | null },
  D,
>(page: SyncPage<T>, toDto: (item: T) => D): SyncPageDto & { changes: D[] } {
  return {
    changes: page.items.filter((item) => item.deletedAt === null).map(toDto),
    tombstones: page.items.flatMap(({ id, deletedAt }) =>
      deletedAt ? [{ id, deletedAt: deletedAt.toISOString() }] : []
    ),
    nextCursor: page.nextCursor,
    hasMore: page.hasMore,
  };
}
