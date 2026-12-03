import { ApiProperty } from "@nestjs/swagger";

export class MediaResponseDto {
  @ApiProperty({ format: "uuid" })
  id!: string;

  @ApiProperty({ format: "uuid" })
  familyId!: string;

  @ApiProperty({ format: "uuid" })
  uploaderId!: string;

  @ApiProperty({ enum: ["image/jpeg", "image/png", "image/webp"] })
  mimeType!: string;

  @ApiProperty({ example: 142857 })
  sizeBytes!: number;

  @ApiProperty({ example: 1280 })
  width!: number;

  @ApiProperty({ example: 960 })
  height!: number;

  @ApiProperty({ format: "date-time" })
  createdAt!: string;
}
