import { ApiProperty, ApiPropertyOptional } from "@nestjs/swagger";
import { Type } from "class-transformer";
import {
  IsIn,
  IsObject,
  IsOptional,
  IsString,
  IsUUID,
  Matches,
  MaxLength,
  ValidateIf,
  ValidateNested,
} from "class-validator";
import type { MessageType } from "../../application/chat.repository.js";
import { LocationSnapshotDto } from "./location-snapshot.dto.js";

export const MESSAGE_BODY_MAX_LENGTH = 4000;

export const MESSAGE_TYPES: readonly MessageType[] = [
  "TEXT",
  "PHOTO",
  "LOCATION",
  "HELP",
];

const typeOf = (dto: SendMessageDto): MessageType => dto.type ?? "TEXT";

const hasBody = (dto: SendMessageDto) =>
  typeOf(dto) !== "LOCATION" && typeOf(dto) !== "PHOTO";

const hasMedia = (dto: SendMessageDto) => typeOf(dto) === "PHOTO";

/** LOCATION needs a snapshot; HELP may carry one, and null means none. */
const hasLocation = (dto: SendMessageDto) =>
  typeOf(dto) === "LOCATION" ||
  (typeOf(dto) === "HELP" && dto.location != null);

/**
 * POST /v1/conversations/:id/messages – send a message (F16, F18, F20).
 *
 * `type` picks the payload: `body` for TEXT, `location` for LOCATION, `body`
 * and an optional `location` for HELP, `mediaId` for PHOTO.
 *
 * There is deliberately no `senderId`: the sender is always the caller from
 * the JWT, and the global ValidationPipe strips any forged one.
 */
export class SendMessageDto {
  @ApiProperty({
    description:
      "Client-generated UUID, the idempotency key. Sending the same id again returns the message already stored instead of creating a second one.",
    format: "uuid",
    example: "0b6f1c3e-7d2a-4f5b-9c8d-1e2f3a4b5c6d",
  })
  @IsUUID("all")
  clientMessageId!: string;

  @ApiPropertyOptional({
    description:
      "Message type. Omit it for a text message, as before F18. HELP is a request for help written by a member to the family (F20): an ordinary message with the same access rules, not an emergency service, and its delivery is not instant or guaranteed. It is accepted only in the family GROUP conversation; a DIRECT conversation answers 400. PHOTO arrives in a later change.",
    enum: MESSAGE_TYPES,
    default: "TEXT",
  })
  @IsOptional()
  @IsIn(MESSAGE_TYPES)
  type?: MessageType;

  @ApiPropertyOptional({
    description:
      "Message text, required for TEXT and HELP. Must contain a non-whitespace character.",
    minLength: 1,
    maxLength: MESSAGE_BODY_MAX_LENGTH,
    example: "Dinner at 7?",
  })
  @ValidateIf(hasBody)
  @IsString()
  @Matches(/\S/, { message: "body must not be blank" })
  @MaxLength(MESSAGE_BODY_MAX_LENGTH)
  body?: string;

  @ApiPropertyOptional({
    description:
      "Media ID of an uploaded photo, required for PHOTO. The sender must have uploaded it to the conversation's family.",
    format: "uuid",
  })
  @ValidateIf(hasMedia)
  @IsUUID("all")
  mediaId?: string;

  @ApiPropertyOptional({
    description:
      "Required for LOCATION, optional for HELP (omit it or send null when the sender attaches no location). A one-off snapshot: stored once, never updated, and never live tracking. `capturedAt` may be at most 5 minutes ahead of the server clock, otherwise 400; an old time is accepted, and the app shows its age.",
    type: LocationSnapshotDto,
    nullable: true,
  })
  @ValidateIf(hasLocation)
  @IsObject()
  @ValidateNested()
  @Type(() => LocationSnapshotDto)
  location?: LocationSnapshotDto | null;
}
