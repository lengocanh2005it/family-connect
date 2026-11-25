import { ApiProperty } from "@nestjs/swagger";

/**
 * Standard error envelope: `{ code, message }`.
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
}
