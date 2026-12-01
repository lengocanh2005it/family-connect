import { ApiProperty } from "@nestjs/swagger";
import type { MomentRecord } from "../../application/moment.repository.js";
import { summarizeReactions } from "../../application/reaction.use-cases.js";
import { ReactionSummaryDto, toReactionSummaryDto } from "./reaction.dto.js";

export class MomentPlaceResponseDto {
  @ApiProperty({ example: "Da Lat" })
  label!: string;

  @ApiProperty({ type: Number, nullable: true, example: 11.94 })
  lat!: number | null;

  @ApiProperty({ type: Number, nullable: true, example: 108.44 })
  lon!: number | null;
}

export class MomentResponseDto {
  @ApiProperty({ format: "uuid" })
  id!: string;

  @ApiProperty({ format: "uuid" })
  familyId!: string;

  @ApiProperty({ format: "uuid", description: "The author's Profile ID." })
  authorId!: string;

  @ApiProperty({ type: String, nullable: true })
  caption!: string | null;

  @ApiProperty({
    type: MomentPlaceResponseDto,
    nullable: true,
    description:
      "The place the author chose. It is user-provided and never verified.",
  })
  place!: MomentPlaceResponseDto | null;

  @ApiProperty({
    type: [String],
    format: "uuid",
    description:
      "Photo IDs in display order. Load each with GET /v1/media/{id} and the Authorization header; there is no public URL.",
  })
  mediaIds!: string[];

  @ApiProperty({ format: "date-time", description: "When it happened." })
  momentAt!: string;

  @ApiProperty({ format: "date-time" })
  createdAt!: string;

  @ApiProperty({ format: "date-time" })
  updatedAt!: string;

  @ApiProperty({
    type: ReactionSummaryDto,
    description: "Reaction counts and the caller's own reaction.",
  })
  reactions!: ReactionSummaryDto;
}

/** `callerId` decides `reactions.myReaction`. */
export function toMomentDto(
  moment: MomentRecord,
  callerId: string
): MomentResponseDto {
  return {
    id: moment.id,
    familyId: moment.familyId,
    authorId: moment.authorId,
    caption: moment.caption,
    place: moment.place,
    mediaIds: moment.mediaIds,
    momentAt: moment.momentAt.toISOString(),
    createdAt: moment.createdAt.toISOString(),
    updatedAt: moment.updatedAt.toISOString(),
    reactions: toReactionSummaryDto(
      summarizeReactions(moment.reactions, callerId)
    ),
  };
}
