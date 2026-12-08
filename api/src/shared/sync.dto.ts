import { ApiProperty, ApiPropertyOptional } from "@nestjs/swagger";
import { Type } from "class-transformer";
import {
  IsInt,
  IsOptional,
  IsString,
  Max,
  MaxLength,
  Min,
} from "class-validator";
import {
  DEFAULT_SYNC_LIMIT,
  MAX_SYNC_LIMIT,
  type SyncPage,
} from "./sync-cursor.js";

/** Far above any cursor the server issues (about 150 characters). */
const MAX_CURSOR_LENGTH = 512;

/** Query of every `.../changes` sync route (docs/contracts/sync.md). */
export class SyncQueryDto {
  @ApiPropertyOptional({
    maxLength: MAX_CURSOR_LENGTH,
    description:
      "Opaque `nextCursor` from the previous call on this same route. Omit for a full snapshot. Malformed or from another route → 400 SYNC_CURSOR_INVALID. Never parse or build it on the client.",
  })
  @IsOptional()
  @IsString()
  @MaxLength(MAX_CURSOR_LENGTH)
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

/** An item the client must delete from its cache. It carries no content. */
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
    description: "Items to delete locally. Always empty without `since`.",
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

/** A row of a change stream: removed when `deletedAt` is set. */
export type SyncItem = { id: string; deletedAt: Date | null };

/** Splits a page into upserts (`changes`) and content-free `tombstones`. */
export function toSyncPageDto<T extends SyncItem, D>(
  page: SyncPage<T>,
  toDto: (item: T) => D
): SyncPageDto & { changes: D[] } {
  return {
    changes: page.items.filter((item) => item.deletedAt === null).map(toDto),
    tombstones: page.items.flatMap(({ id, deletedAt }) =>
      deletedAt ? [{ id, deletedAt: deletedAt.toISOString() }] : []
    ),
    nextCursor: page.nextCursor,
    hasMore: page.hasMore,
  };
}
