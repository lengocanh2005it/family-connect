import { ApiProperty } from "@nestjs/swagger";
import { MomentAuthorDto } from "./moment-response.dto.js";

export class CommentResponseDto {
  @ApiProperty({ description: "Comment ID.", format: "uuid" })
  id!: string;

  @ApiProperty({ description: "Moment ID.", format: "uuid" })
  momentId!: string;

  @ApiProperty({ description: "Author Profile ID.", format: "uuid" })
  authorId!: string;

  @ApiProperty({ type: MomentAuthorDto })
  author!: MomentAuthorDto;

  @ApiProperty({ description: "Comment text.", example: "Great photo!" })
  body!: string;

  @ApiProperty({
    description: "Server creation timestamp (ISO-8601).",
    format: "date-time",
  })
  createdAt!: string;

  @ApiProperty({
    description: "Server last update timestamp (ISO-8601).",
    format: "date-time",
  })
  updatedAt!: string;
}

export class CommentPageResponseDto {
  @ApiProperty({ type: [CommentResponseDto] })
  items!: CommentResponseDto[];

  @ApiProperty({
    description:
      "Opaque cursor for the next page. Null when there are no more comments.",
    type: String,
    nullable: true,
  })
  nextCursor!: string | null;
}
