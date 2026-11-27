import { ApiProperty } from "@nestjs/swagger";

export class FamilyErrorResponseDto {
  @ApiProperty()
  code!: string;

  @ApiProperty()
  message!: string;
}
