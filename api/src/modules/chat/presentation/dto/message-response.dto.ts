import { ApiProperty } from "@nestjs/swagger";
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
      "Only TEXT for now. PHOTO and LOCATION arrive with F18. Clients must tolerate unknown values.",
    enum: ["TEXT"],
    example: "TEXT",
  })
  type!: string;

  @ApiProperty({
    description: "Message text. Null for future non-text types.",
    type: String,
    nullable: true,
    example: "Dinner at 7?",
  })
  body!: string | null;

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
