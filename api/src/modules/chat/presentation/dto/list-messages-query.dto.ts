import { ApiPropertyOptional } from "@nestjs/swagger";
import { Type } from "class-transformer";
import { IsInt, IsOptional, IsString, Max, Min } from "class-validator";

/** GET /v1/conversations/:id/messages – query for one page of history. */
export class ListMessagesQueryDto {
  @ApiPropertyOptional({
    description:
      "Opaque position from `nextCursor` of the previous page; malformed → 400 VALIDATION_FAILED. Omit for the newest page. Do not parse or build it on the client.",
  })
  @IsOptional()
  @IsString()
  cursor?: string;

  @ApiPropertyOptional({
    description: "Page size.",
    minimum: 1,
    maximum: 100,
    default: 30,
  })
  @IsOptional()
  @Type(() => Number)
  @IsInt()
  @Min(1)
  @Max(100)
  limit?: number;
}
