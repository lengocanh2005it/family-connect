import { ApiProperty } from "@nestjs/swagger";
import { IsUUID } from "class-validator";

/** POST /v1/families/:id/transfer-ownership */
export class TransferOwnershipDto {
  @ApiProperty({
    description:
      "Profile ID of the new Owner. Must be another active member of the Family.",
    format: "uuid",
  })
  @IsUUID("all")
  userId!: string;
}
