import { ApiPropertyOptional } from "@nestjs/swagger";
import { IsArray, IsIn, IsOptional, IsUUID } from "class-validator";

/** PATCH /v1/shares/:id – update visibility or recipients. */
export class UpdateShareDto {
  @ApiPropertyOptional({
    description: "Visibility mode.",
    enum: ["FAMILY", "RECIPIENTS"],
  })
  @IsOptional()
  @IsIn(["FAMILY", "RECIPIENTS"])
  visibilityMode?: string;

  @ApiPropertyOptional({
    description: "Recipient user IDs (when SELECTED).",
    type: [String],
  })
  @IsOptional()
  @IsArray()
  @IsUUID("4", { each: true })
  recipients?: string[];
}
