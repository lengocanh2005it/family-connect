import { ApiProperty } from "@nestjs/swagger";

export class FamilyResponseDto {
  @ApiProperty({ format: "uuid" })
  id!: string;

  @ApiProperty()
  name!: string;
}
