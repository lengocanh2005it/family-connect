import { ApiProperty } from "@nestjs/swagger";
import type { MessageRecord } from "../../application/chat.repository.js";
import { LocationSnapshotDto } from "./location-snapshot.dto.js";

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
      "TEXT, PHOTO, LOCATION or HELP (a request for help to the family, F20; not an emergency service). Clients must tolerate unknown values.",
    enum: ["TEXT", "PHOTO", "LOCATION", "HELP"],
    example: "TEXT",
  })
  type!: string;

  @ApiProperty({
    description:
      "Message text of a TEXT or HELP message. Null for every other type.",
    type: String,
    nullable: true,
    example: "Dinner at 7?",
  })
  body!: string | null;

  @ApiProperty({
    description:
      "Media ID of a PHOTO message. Download it with GET /v1/media/{mediaId}. Null for every other type.",
    type: String,
    nullable: true,
    format: "uuid",
  })
  mediaId!: string | null;

  @ApiProperty({
    description:
      "The snapshot of a LOCATION message, or of a HELP message sent with one: the values as sent, the capture time as the same instant in UTC, never updated. Null otherwise.",
    type: LocationSnapshotDto,
    nullable: true,
  })
  location!: LocationSnapshotDto | null;

  @ApiProperty({
    description: "Server time (ISO-8601). Order and merge by this and `id`.",
    format: "date-time",
    example: "2026-11-27T02:05:00.000Z",
  })
  createdAt!: string;
}

/** The one mapping of a stored message, shared by history and sync. */
export const toMessageDto = (message: MessageRecord): MessageResponseDto => ({
  id: message.id,
  conversationId: message.conversationId,
  senderId: message.senderId,
  clientMessageId: message.clientMessageId,
  type: message.type,
  body: message.body,
  mediaId: message.mediaId,
  location: message.location && {
    ...message.location,
    capturedAt: message.location.capturedAt.toISOString(),
  },
  createdAt: message.createdAt.toISOString(),
});

/** One page of history, newest message first. */
export class MessagePageResponseDto {
  @ApiProperty({ type: [MessageResponseDto] })
  items!: MessageResponseDto[];

  @ApiProperty({
    description:
      "Opaque position of the next (older) page. Null when there are no older messages.",
    type: String,
    nullable: true,
  })
  nextCursor!: string | null;
}
