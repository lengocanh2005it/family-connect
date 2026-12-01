import { ApiProperty } from "@nestjs/swagger";
import { IsUUID } from "class-validator";

/** POST /v1/families/:id/conversations/direct – open a DM with one member. */
export class OpenDirectConversationDto {
  @ApiProperty({
    description:
      "Profile ID of the other member. Must be an active member of the same family and not the caller.",
    format: "uuid",
  })
  @IsUUID("all")
  userId!: string;
}
