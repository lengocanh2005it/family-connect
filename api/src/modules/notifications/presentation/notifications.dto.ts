import { ApiProperty, ApiPropertyOptional } from "@nestjs/swagger";
import { Type } from "class-transformer";
import { SyncPageDto } from "../../../shared/sync.dto.js";
import {
  IsInt,
  IsOptional,
  IsString,
  Max,
  MaxLength,
  Min,
} from "class-validator";
import {
  NOTIFICATION_ENTITY_TYPES,
  NOTIFICATION_EVENT_TYPES,
  type NotificationEntityType,
  type NotificationEventType,
} from "../application/notification.port.js";

export const DEFAULT_INBOX_LIMIT = 20;
export const MAX_INBOX_LIMIT = 50;

export class ListNotificationsQueryDto {
  @ApiPropertyOptional({
    description:
      "Opaque `nextCursor` from the previous page. Omit for the newest page.",
  })
  @IsOptional()
  @IsString()
  @MaxLength(200)
  cursor?: string;

  @ApiPropertyOptional({
    description: "Page size.",
    minimum: 1,
    maximum: MAX_INBOX_LIMIT,
    default: DEFAULT_INBOX_LIMIT,
  })
  @IsOptional()
  @Type(() => Number)
  @IsInt()
  @Min(1)
  @Max(MAX_INBOX_LIMIT)
  limit?: number;
}

export class NotificationDto {
  @ApiProperty({ format: "uuid" })
  id!: string;

  @ApiProperty({ format: "uuid", description: "Family the event happened in." })
  familyId!: string;

  @ApiProperty({
    enum: NOTIFICATION_EVENT_TYPES,
    enumName: "NotificationType",
    example: "GROUP_MESSAGES",
    description:
      "MEMBER_JOINED: someone joined the family. COMMENT_ADDED: a comment on a moment. CHECKIN_CREATED: a check-in. DM_RECEIVED: a direct message. GROUP_MESSAGES: new messages in the family chat, collapsed into one row (see `count`). HELP_REQUESTED: a member asked the family for help in the family chat (F20); one row per help message, never collapsed, and not an emergency alert. Clients must tolerate unknown values.",
  })
  type!: NotificationEventType;

  @ApiProperty({
    enum: NOTIFICATION_ENTITY_TYPES,
    enumName: "NotificationEntityType",
    example: "CONVERSATION",
    description:
      "Fixed by `type`: MEMBER_JOINED→PROFILE, COMMENT_ADDED→COMMENT, CHECKIN_CREATED→CHECKIN, DM_RECEIVED→MESSAGE, GROUP_MESSAGES→CONVERSATION, HELP_REQUESTED→MESSAGE.",
  })
  entityType!: NotificationEntityType;

  @ApiProperty({
    format: "uuid",
    description:
      "The joined profile, comment, check-in, direct message or group conversation.",
  })
  entityId!: string;

  @ApiProperty({
    type: String,
    format: "uuid",
    nullable: true,
    description:
      "What to open when the entity lives inside another one: the moment of a comment, the conversation of a direct message. Null otherwise.",
  })
  parentId!: string | null;

  @ApiProperty({
    type: String,
    format: "uuid",
    nullable: true,
    description:
      "Who caused the event; for GROUP_MESSAGES the sender of the latest message. Null if that profile was deleted.",
  })
  actorId!: string | null;

  @ApiProperty({ type: String, nullable: true, example: "Bảo" })
  actorDisplayName!: string | null;

  @ApiProperty({
    minimum: 1,
    example: 5,
    description:
      'Events collapsed into this row, for "5 new messages in the family chat". Always 1 except GROUP_MESSAGES.',
  })
  count!: number;

  @ApiProperty({
    format: "date-time",
    example: "2026-12-08T08:00:05.000Z",
    description:
      "Time of the latest event in the row. The list is sorted by it (newest first). An unread GROUP_MESSAGES row moves forward when a new message arrives.",
  })
  latestAt!: string;

  @ApiProperty({
    type: String,
    format: "date-time",
    nullable: true,
    example: null,
    description: "Null while unread.",
  })
  readAt!: string | null;

  @ApiProperty({ format: "date-time", example: "2026-12-08T08:00:01.000Z" })
  createdAt!: string;
}

export class NotificationPageDto {
  @ApiProperty({
    type: [NotificationDto],
    description: "Newest first by latestAt, then id.",
  })
  items!: NotificationDto[];

  @ApiProperty({
    type: String,
    nullable: true,
    description: "Pass as `cursor` for the next page; null on the last page.",
  })
  nextCursor!: string | null;
}

export class UnreadCountDto {
  @ApiProperty({
    minimum: 0,
    example: 3,
    description:
      "Unread inbox rows (a collapsed group chat row counts once), for the navigation badge.",
  })
  count!: number;
}

export class NotificationChangesPageDto extends SyncPageDto {
  @ApiProperty({
    type: [NotificationDto],
    description: "New or changed inbox rows: upsert by `id`.",
  })
  changes!: NotificationDto[];
}
