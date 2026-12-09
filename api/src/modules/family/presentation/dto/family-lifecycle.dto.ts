import { ApiProperty, ApiPropertyOptional } from "@nestjs/swagger";
import { IsOptional, IsUUID } from "class-validator";

export class LeaveFamilyDto {
  @ApiProperty({
    format: "uuid",
    description: "UUID reused on retry of this leave action.",
  })
  @IsUUID()
  requestId!: string;

  @ApiPropertyOptional({
    format: "uuid",
    description:
      "New Owner. Required for an Owner leaving; forbidden for a Member (400 INVALID_OWNER_TRANSFER).",
  })
  @IsOptional()
  @IsUUID()
  transferToUserId?: string;
}

export class RemoveFamilyMemberDto {
  @ApiProperty({
    format: "uuid",
    description: "UUID reused on retry of this remove action.",
  })
  @IsUUID()
  requestId!: string;
}

export class DissolveFamilyDto {
  @ApiProperty({
    format: "uuid",
    description: "UUID reused on retry of this dissolve action.",
  })
  @IsUUID()
  requestId!: string;
}
