import { ApiProperty } from "@nestjs/swagger";
import { LocationSnapshotDto } from "./location-snapshot.dto.js";
import { MESSAGE_TYPES } from "./send-message.dto.js";
import { SyncPageDto } from "../../../../shared/sync.dto.js";

/** A stored message. `id` and `createdAt` are assigned by the server. */
export class MessageResponseDto {
  @ApiProperty({ description: "Server message ID.", format: "uuid" })
  id!: string;

  @ApiProperty({ description: "Conversation ID.", format: "uuid" })
  conversationId!: string;

  @ApiProperty({
    description: "Sender user ID, always taken from the token.",
    format: "uuid",
  })
  senderId!: string;

  @ApiProperty({
    description:
      "Idempotency key sent by the client. Use it to match the optimistic pending message.",
    format: "uuid",
  })
  clientMessageId!: string;

  @ApiProperty({
    description:
      "Which payload the message carries. Clients must tolerate unknown values.",
    enum: MESSAGE_TYPES,
    example: "TEXT",
  })
  type!: string;

  @ApiProperty({
    description: "Message text for TEXT, null for other types.",
    type: String,
    nullable: true,
    example: "Dinner at 7?",
  })
  body!: string | null;

  @ApiProperty({
    description:
      "The snapshot for LOCATION, exactly as sent and never updated (T09). Null for other types.",
    type: LocationSnapshotDto,
    nullable: true,
  })
  location!: LocationSnapshotDto | null;

  @ApiProperty({
    description:
      "The photo for PHOTO, null for other types. Download it with GET /v1/media/{mediaId} (bearer token, family members only); there is no public URL.",
    type: String,
    format: "uuid",
    nullable: true,
  })
  mediaId!: string | null;

  @ApiProperty({
    description: "Server time (ISO-8601). Order and merge by this and `id`.",
    format: "date-time",
    example: "2026-11-27T02:05:00.000Z",
  })
  createdAt!: string;
}

/** One page of history, newest message first. */
export class MessagePageResponseDto {
  @ApiProperty({ type: [MessageResponseDto] })
  items!: MessageResponseDto[];

  @ApiProperty({
    description:
      "Opaque cursor for the next (older) page. Null when there are no older messages.",
    type: String,
    nullable: true,
  })
  nextCursor!: string | null;
}

/** GET /v1/conversations/:id/messages/changes – one page of the message stream. */
export class MessageChangesResponseDto extends SyncPageDto {
  @ApiProperty({
    type: [MessageResponseDto],
    description:
      "Messages sent or changed since the cursor, oldest change first. Upsert by id. A deleted message only appears in `tombstones`, without its body.",
  })
  changes!: MessageResponseDto[];
}
