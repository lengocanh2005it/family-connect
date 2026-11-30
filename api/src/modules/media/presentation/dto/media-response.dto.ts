import { ApiProperty } from "@nestjs/swagger";

/** Returned by POST /v1/families/:id/media. The file itself has no public URL. */
export class MediaResponseDto {
  @ApiProperty({
    format: "uuid",
    description:
      "Media id. Download with GET /v1/media/{id} (bearer token, family members only).",
  })
  id!: string;

  @ApiProperty({ format: "uuid" })
  familyId!: string;

  @ApiProperty({ format: "uuid" })
  uploaderId!: string;

  @ApiProperty({
    enum: ["image/jpeg", "image/png", "image/webp"],
    description: "Detected from the file's bytes, not from the request.",
  })
  mimeType!: string;

  @ApiProperty({ description: "Size of the stored, re-encoded file." })
  sizeBytes!: number;

  @ApiProperty({ description: "Pixels, after applying EXIF orientation." })
  width!: number;

  @ApiProperty()
  height!: number;

  @ApiProperty({ format: "date-time" })
  createdAt!: string;
}
