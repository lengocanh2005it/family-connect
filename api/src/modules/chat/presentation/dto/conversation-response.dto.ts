import { ApiProperty } from "@nestjs/swagger";

/** A conversation the caller is a member of. */
export class ConversationResponseDto {
  @ApiProperty({ description: "Conversation ID.", format: "uuid" })
  id!: string;

  @ApiProperty({
    description: "Family the conversation belongs to.",
    format: "uuid",
  })
  familyId!: string;

  @ApiProperty({
    description:
      "GROUP is the one family chat. DIRECT arrives with F17. Clients must tolerate unknown values.",
    enum: ["GROUP", "DIRECT"],
    example: "GROUP",
  })
  type!: string;

  @ApiProperty({
    description: "Server creation time (ISO-8601).",
    format: "date-time",
    example: "2026-11-27T02:00:00.000Z",
  })
  createdAt!: string;
}

/** A DIRECT conversation, with the other Family Member in it. */
export class DirectConversationResponseDto extends ConversationResponseDto {
  @ApiProperty({
    description: "Profile ID of the other Family Member in the conversation.",
    format: "uuid",
  })
  peerUserId!: string;
}
