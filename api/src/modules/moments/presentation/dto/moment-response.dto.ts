import { ApiProperty, ApiPropertyOptional } from "@nestjs/swagger";

export class MomentAuthorDto {
  @ApiProperty({ description: "Author Profile ID.", format: "uuid" })
  id!: string;

  @ApiProperty({ description: "Author display name.", example: "Minh" })
  displayName!: string;

  @ApiProperty({
    description: "Optional avatar storage path.",
    type: String,
    nullable: true,
    example: null,
  })
  avatarPath!: string | null;
}

export class MomentMediaItemDto {
  @ApiProperty({ description: "MediaObject ID.", format: "uuid" })
  id!: string;

  @ApiProperty({ description: "MIME type.", example: "image/jpeg" })
  mimeType!: string;

  @ApiProperty({ description: "Size in bytes.", example: 245120 })
  sizeBytes!: number;

  @ApiProperty({ description: "Display order (0-based).", example: 0 })
  sortOrder!: number;
}

export class MomentResponseDto {
  @ApiProperty({ description: "Moment ID.", format: "uuid" })
  id!: string;

  @ApiProperty({ description: "Family ID.", format: "uuid" })
  familyId!: string;

  @ApiProperty({ description: "Author Profile ID.", format: "uuid" })
  authorId!: string;

  @ApiProperty({
    description: "Client idempotency key.",
    format: "uuid",
  })
  requestId!: string;

  @ApiProperty({ type: MomentAuthorDto })
  author!: MomentAuthorDto;

  @ApiProperty({
    description: "Optional caption text.",
    type: String,
    nullable: true,
    example: "Sunset in Da Lat",
  })
  caption!: string | null;

  @ApiProperty({
    description: "Optional user-picked place name.",
    type: String,
    nullable: true,
    example: "Ho Xuan Huong, Da Lat",
  })
  placeName!: string | null;

  @ApiProperty({
    description: "Optional latitude.",
    type: Number,
    nullable: true,
    example: 11.9404,
  })
  lat!: number | null;

  @ApiProperty({
    description: "Optional longitude.",
    type: Number,
    nullable: true,
    example: 108.4583,
  })
  lon!: number | null;

  @ApiProperty({
    description: "Remembered time of the moment (ISO-8601).",
    format: "date-time",
  })
  momentAt!: string;

  @ApiProperty({
    description: "Server creation timestamp (ISO-8601).",
    format: "date-time",
  })
  createdAt!: string;

  @ApiProperty({
    description: "Server last update timestamp (ISO-8601).",
    format: "date-time",
  })
  updatedAt!: string;

  @ApiProperty({ type: [MomentMediaItemDto] })
  media!: MomentMediaItemDto[];

  @ApiProperty({
    description: "Count of non-deleted comments on this moment.",
    example: 0,
  })
  commentCount!: number;

  @ApiProperty({
    description: "Reaction counts keyed by reaction type.",
    type: "object",
    additionalProperties: { type: "integer" },
    example: {},
  })
  reactionCounts!: Record<string, number>;

  @ApiPropertyOptional({
    description:
      "Caller's own reaction type on this moment, null when none. Populated by the reactions backend (W3-H6).",
    type: String,
    nullable: true,
    example: null,
  })
  myReaction?: string | null;
}

export class MomentPageResponseDto {
  @ApiProperty({ type: [MomentResponseDto] })
  items!: MomentResponseDto[];

  @ApiProperty({
    description:
      "Opaque cursor for the next (older) page. Null when there are no older moments.",
    type: String,
    nullable: true,
  })
  nextCursor!: string | null;
}
