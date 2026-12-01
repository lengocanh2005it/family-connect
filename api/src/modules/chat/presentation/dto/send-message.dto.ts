import { ApiProperty } from "@nestjs/swagger";
import { IsString, IsUUID, Matches, MaxLength } from "class-validator";

export const MESSAGE_BODY_MAX_LENGTH = 4000;

/**
 * POST /v1/conversations/:id/messages – send a text message.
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

  @ApiProperty({
    description: "Message text. Must contain a non-whitespace character.",
    minLength: 1,
    maxLength: MESSAGE_BODY_MAX_LENGTH,
    example: "Dinner at 7?",
  })
  @IsString()
  @Matches(/\S/, { message: "body must not be blank" })
  @MaxLength(MESSAGE_BODY_MAX_LENGTH)
  body!: string;
}
