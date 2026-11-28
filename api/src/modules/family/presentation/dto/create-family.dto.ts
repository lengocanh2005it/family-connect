import { ApiProperty } from "@nestjs/swagger";
import { Transform } from "class-transformer";
import { IsString, IsUUID, Length, Matches } from "class-validator";

export class CreateFamilyDto {
  @ApiProperty({ description: "Family name, 1–60 characters after trimming." })
  @Transform(({ value }: { value: unknown }) =>
    typeof value === "string" ? value.trim() : value
  )
  @IsString()
  @Length(1, 60)
  @Matches(/^[^\u0000\uD800-\uDFFF]+(?![\s\S])/u)
  name!: string;

  @ApiProperty({
    format: "uuid",
    description: "UUID reused on retry of this create action.",
  })
  @IsUUID()
  requestId!: string;
}
