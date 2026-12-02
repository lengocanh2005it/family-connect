import { ApiPropertyOptional } from "@nestjs/swagger";
import { IsArray, IsIn, IsUUID, ValidateIf } from "class-validator";

/** PATCH /v1/shares/:id – update visibility or recipients. */
export class UpdateShareDto {
  @ApiPropertyOptional({
    description: "Visibility mode.",
    enum: ["FAMILY", "RECIPIENTS"],
  })
  @ValidateIf((_obj, value) => value !== undefined)
  @IsIn(["FAMILY", "RECIPIENTS"])
  visibilityMode?: string;

  @ApiPropertyOptional({
    description: "Recipient user IDs (when RECIPIENTS).",
    type: [String],
  })
  @ValidateIf((_obj, value) => value !== undefined)
  @IsArray()
  @IsUUID("4", { each: true })
  recipients?: string[];
}
