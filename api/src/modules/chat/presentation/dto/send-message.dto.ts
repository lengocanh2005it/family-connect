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
import type { MessageRecord } from "../../application/chat.repository.js";
import { LocationSnapshotDto } from "./location-snapshot.dto.js";

export const MESSAGE_BODY_MAX_LENGTH = 4000;
type MessageType = MessageRecord["type"];

export const MESSAGE_TYPES: readonly MessageType[] = [
  "TEXT",
  "LOCATION",
  "PHOTO",
];

const isType = (type: MessageType) => (dto: SendMessageDto) =>
  (dto.type ?? "TEXT") === type;

/**
 * POST /v1/conversations/:id/messages – send a message (F16, F18).
 *
 * `type` picks the payload: `body` for TEXT, `location` for LOCATION,
 * `mediaId` for PHOTO. Fields of the other types are ignored.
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
      "Message type. Omit it for a text message, as before F18. PHOTO is in the contract but rejected with 400 until media storage (#32) exists.",
    enum: MESSAGE_TYPES,
    default: "TEXT",
  })
  @IsOptional()
  @IsIn(MESSAGE_TYPES)
  type?: MessageType;

  @ApiPropertyOptional({
    description:
      "Message text, required for TEXT. Must contain a non-whitespace character.",
    minLength: 1,
    maxLength: MESSAGE_BODY_MAX_LENGTH,
    example: "Dinner at 7?",
  })
  @ValidateIf(isType("TEXT"))
  @IsString()
  @Matches(/\S/, { message: "body must not be blank" })
  @MaxLength(MESSAGE_BODY_MAX_LENGTH)
  body?: string;

  @ApiPropertyOptional({
    description:
      "Required for LOCATION. A one-off snapshot: it is stored as sent, never updated, and never becomes live tracking.",
    type: LocationSnapshotDto,
  })
  @ValidateIf(isType("LOCATION"))
  @IsObject()
  @ValidateNested()
  @Type(() => LocationSnapshotDto)
  location?: LocationSnapshotDto;

  @ApiPropertyOptional({
    description:
      "Required for PHOTO: the id of media the caller uploaded to this family (#32).",
    format: "uuid",
  })
  @ValidateIf(isType("PHOTO"))
  @IsUUID("all")
  mediaId?: string;
}
