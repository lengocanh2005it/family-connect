import { ApiProperty } from "@nestjs/swagger";
import { IsIn } from "class-validator";
import {
  REACTION_TYPES,
  type ReactionType,
} from "../../application/moment-reaction.repository.js";

export class SetReactionDto {
  @ApiProperty({
    description:
      "The caller's reaction. Replaces their earlier one: a member holds one reaction per moment.",
    enum: REACTION_TYPES,
    enumName: "ReactionType",
    example: "LIKE",
  })
  @IsIn(REACTION_TYPES)
  type!: ReactionType;
}

export class ReactionCountsDto {
  @ApiProperty({ example: 2 })
  LIKE!: number;

  @ApiProperty({ example: 1 })
  LOVE!: number;

  @ApiProperty({ example: 0 })
  HAHA!: number;

  @ApiProperty({ example: 0 })
  WOW!: number;

  @ApiProperty({ example: 0 })
  SAD!: number;
}

export class ReactionStateResponseDto {
  @ApiProperty({
    type: ReactionCountsDto,
    description:
      "Count per reaction type on the moment. Every type is present.",
  })
  reactionCounts!: ReactionCountsDto;

  @ApiProperty({
    description: "The caller's own reaction, null when they have none.",
    enum: REACTION_TYPES,
    enumName: "ReactionType",
    nullable: true,
    example: "LIKE",
  })
  myReaction!: ReactionType | null;
}
