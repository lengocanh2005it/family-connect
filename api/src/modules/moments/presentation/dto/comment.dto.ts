import { ApiProperty } from "@nestjs/swagger";
import { Transform } from "class-transformer";
import { IsString, IsUUID, Length } from "class-validator";
import type { CommentRecord } from "../../application/comment.repository.js";
import { MAX_COMMENT_LENGTH } from "../../application/comment.use-cases.js";
import { trim } from "./create-moment.dto.js";

/** PATCH /v1/moments/:id/comments/:commentId */
export class UpdateCommentDto {
  @ApiProperty({
    description: `Comment text, 1–${MAX_COMMENT_LENGTH} characters after trimming.`,
    example: "Lovely!",
  })
  @Transform(trim)
  @IsString()
  @Length(1, MAX_COMMENT_LENGTH)
  body!: string;
}

/** POST /v1/moments/:id/comments */
export class CreateCommentDto extends UpdateCommentDto {
  @ApiProperty({
    format: "uuid",
    description:
      "One UUID per Send tap, reused on every retry. The same requestId never adds a second comment.",
  })
  @IsUUID()
  requestId!: string;
}

export class CommentResponseDto {
  @ApiProperty({ format: "uuid" })
  id!: string;

  @ApiProperty({ format: "uuid" })
  momentId!: string;

  @ApiProperty({ format: "uuid", description: "The author's Profile ID." })
  authorId!: string;

  @ApiProperty()
  body!: string;

  @ApiProperty({ format: "date-time" })
  createdAt!: string;

  @ApiProperty({ format: "date-time" })
  updatedAt!: string;
}

export class CommentPageDto {
  @ApiProperty({
    type: [CommentResponseDto],
    description: "Oldest first. Deleted comments are left out.",
  })
  items!: CommentResponseDto[];

  @ApiProperty({
    type: String,
    nullable: true,
    description: "Pass as `cursor` for the next (newer) page; null at the end.",
  })
  nextCursor!: string | null;
}

export function toCommentDto(comment: CommentRecord): CommentResponseDto {
  return {
    id: comment.id,
    momentId: comment.momentId,
    authorId: comment.authorId,
    body: comment.body,
    createdAt: comment.createdAt.toISOString(),
    updatedAt: comment.updatedAt.toISOString(),
  };
}
