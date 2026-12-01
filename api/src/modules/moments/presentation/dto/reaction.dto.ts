import { ApiProperty } from "@nestjs/swagger";
import { IsIn } from "class-validator";
import {
  REACTION_TYPES,
  type ReactionSummary,
  type ReactionType,
} from "../../application/reaction.use-cases.js";

/** PUT /v1/moments/:id/reaction */
export class SetReactionDto {
  @ApiProperty({
    enum: REACTION_TYPES,
    enumName: "ReactionType",
    description:
      "The caller's reaction. A member holds one per moment; a new type replaces the old one.",
  })
  @IsIn(REACTION_TYPES)
  type!: ReactionType;
}

/** How many members chose each type. Every type is present. */
export class ReactionCountsDto {
  @ApiProperty({ type: "integer", minimum: 0 })
  LIKE!: number;

  @ApiProperty({ type: "integer", minimum: 0 })
  LOVE!: number;

  @ApiProperty({ type: "integer", minimum: 0 })
  HAHA!: number;

  @ApiProperty({ type: "integer", minimum: 0 })
  WOW!: number;

  @ApiProperty({ type: "integer", minimum: 0 })
  SAD!: number;
}

export class ReactionSummaryDto {
  @ApiProperty({ type: ReactionCountsDto })
  counts!: ReactionCountsDto;

  @ApiProperty({
    enum: REACTION_TYPES,
    enumName: "ReactionType",
    nullable: true,
    description: "The caller's own reaction, or null.",
  })
  myReaction!: ReactionType | null;
}

export function toReactionSummaryDto(
  summary: ReactionSummary
): ReactionSummaryDto {
  return { counts: { ...summary.counts }, myReaction: summary.mine };
}
