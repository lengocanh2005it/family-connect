import { ApiProperty } from "@nestjs/swagger";
import { IsIn } from "class-validator";
import { ShareResponseDto } from "./share-response.dto.js";

/**
 * GET /v1/shares query. Only the caller's own active shares can be listed
 * today; both filters are required so other listings can be added later
 * without changing what this request means.
 */
export class ListSharesQueryDto {
  @ApiProperty({
    enum: ["me"],
    description: "Whose shares to list. Only `me` (the caller) is supported.",
  })
  @IsIn(["me"])
  owner!: "me";

  @ApiProperty({
    enum: ["true"],
    description:
      "Only shares that are ACTIVE and not yet past `expiresAt` on the server clock. Only `true` is supported.",
  })
  @IsIn(["true"])
  active!: "true";
}

/** Returned by GET /v1/shares?owner=me&active=true. */
export class ShareListResponseDto {
  @ApiProperty({
    type: [ShareResponseDto],
    description:
      "The caller's active shares, newest first. Empty when nothing is shared.",
  })
  shares!: ShareResponseDto[];
}
