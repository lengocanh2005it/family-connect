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
import { SyncPageDto } from "../../../shared/sync.dto.js";
import { NOTIFICATION_EVENT_TYPES } from "../application/notification.port.js";

export class ListNotificationsQueryDto {
  @ApiPropertyOptional({ minimum: 1, maximum: 50, default: 20 })
  @IsOptional()
  @Type(() => Number)
  @IsInt()
  @Min(1)
  @Max(50)
  limit: number = 20;

  @ApiPropertyOptional({
    description:
      "Opaque `nextCursor` from the previous page. Omit for the newest page.",
  })
  @IsOptional()
  @IsString()
  @MaxLength(200)
  cursor?: string;
}

export class NotificationDto {
  @ApiProperty({ format: "uuid" })
  id!: string;

  @ApiProperty({ format: "uuid" })
  familyId!: string;

  @ApiProperty({ enum: NOTIFICATION_EVENT_TYPES, example: "GROUP_MESSAGES" })
  type!: string;

  @ApiProperty({
    enum: ["PROFILE", "COMMENT", "CHECKIN", "MESSAGE", "CONVERSATION"],
    description:
      "Fixed by type: MEMBER_JOINED→PROFILE, COMMENT_ADDED→COMMENT, CHECKIN_CREATED→CHECKIN, DM_RECEIVED→MESSAGE, GROUP_MESSAGES→CONVERSATION. For MEMBER_JOINED the entityId is the membership, not a profile: use actorId and parentId.",
    example: "CONVERSATION",
  })
  entityType!: string;

  @ApiProperty({
    format: "uuid",
    description:
      "The comment, check-in, message or conversation. For MEMBER_JOINED, an opaque id of the membership (one per family and profile).",
  })
  entityId!: string;

  @ApiProperty({
    type: String,
    format: "uuid",
    nullable: true,
    description:
      "What to open when the entity lives inside another one: the moment of a comment, the conversation of a DM, the family a member joined.",
  })
  parentId!: string | null;

  @ApiProperty({ type: String, format: "uuid", nullable: true })
  actorId!: string | null;

  @ApiProperty({ type: String, nullable: true, example: "Bảo" })
  actorDisplayName!: string | null;

  @ApiProperty({
    description:
      'Events collapsed into this row ("5 new messages"). Always 1 except GROUP_MESSAGES.',
    example: 5,
  })
  count!: number;

  @ApiProperty({
    description: "Time of the latest event in the row (ISO-8601). Sort key.",
    example: "2026-12-01T08:00:05.000Z",
  })
  latestAt!: string;

  @ApiProperty({ type: String, nullable: true, example: null })
  readAt!: string | null;

  @ApiProperty({ example: "2026-12-01T08:00:01.000Z" })
  createdAt!: string;
}

export class NotificationPageDto {
  @ApiProperty({
    type: [NotificationDto],
    description: "Newest first (latestAt, then id).",
  })
  items!: NotificationDto[];

  @ApiProperty({
    type: String,
    nullable: true,
    description: "Pass as `cursor` for the next page; null on the last page.",
  })
  nextCursor!: string | null;
}

/** GET /v1/notifications/changes: one page of the caller's notification stream. */
export class NotificationChangesResponseDto extends SyncPageDto {
  @ApiProperty({
    type: [NotificationDto],
    description:
      "Notifications created or changed since the cursor (a new event collapsed into a row, a read), oldest change first. Upsert by id. A deleted notification, or one from a family the caller left, only appears in `tombstones`.",
  })
  changes!: NotificationDto[];
}

export class UnreadCountDto {
  @ApiProperty({ example: 3 })
  count!: number;
}
