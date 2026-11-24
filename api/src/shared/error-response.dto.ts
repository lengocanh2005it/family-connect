import { ApiProperty, ApiPropertyOptional } from "@nestjs/swagger";

/**
 * Standard error envelope (Section 6.7.3): `{ code, message, details }`.
 */
export class ErrorResponseDto {
  @ApiProperty({
    description: "Machine-readable error code.",
    example: "SHARE_EXPIRED",
  })
  code!: string;

  @ApiProperty({
    description: "Human-readable explanation.",
    example: "The sharing session has expired.",
  })
  message!: string;

  @ApiPropertyOptional({
    description: "Structured details (validation errors, etc.).",
  })
  details?: Record<string, unknown>;
}
