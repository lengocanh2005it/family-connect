import { ApiProperty, ApiPropertyOptional } from "@nestjs/swagger";
import {
  IsNotEmpty,
  IsOptional,
  IsString,
  IsUUID,
  MaxLength,
} from "class-validator";
import { COMMENT_BODY_MAX_LENGTH } from "../../application/moment.repository.js";

export class CreateCommentDto {
  @ApiPropertyOptional({
    description:
      "Client-generated UUID, the idempotency key (#333). Sending the same id again with the same text returns the comment already stored; with another text it answers 409. Optional for old builds; the current app always sends it.",
    format: "uuid",
  })
  @IsOptional()
  @IsUUID("all")
  clientCommentId?: string;

  @ApiProperty({
    description: "Comment text (trimmed, non-empty).",
    maxLength: COMMENT_BODY_MAX_LENGTH,
    example: "Great photo!",
  })
  @IsString()
  @IsNotEmpty()
  @MaxLength(COMMENT_BODY_MAX_LENGTH)
  body!: string;
}
