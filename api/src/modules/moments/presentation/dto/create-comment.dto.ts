import { ApiProperty } from "@nestjs/swagger";
import { IsNotEmpty, IsString, MaxLength } from "class-validator";
import { COMMENT_BODY_MAX_LENGTH } from "../../application/moment.repository.js";

export class CreateCommentDto {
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
