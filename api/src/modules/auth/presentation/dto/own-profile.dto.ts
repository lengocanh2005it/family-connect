import { applyDecorators } from "@nestjs/common";
import { ApiProperty } from "@nestjs/swagger";
import { Transform } from "class-transformer";
import { IsString, Length, Matches } from "class-validator";

export function DisplayNameField() {
  return applyDecorators(
    ApiProperty({ description: "1–60 characters after trimming." }),
    Transform(({ value }: { value: unknown }) =>
      typeof value === "string" ? value.trim() : value
    ),
    IsString(),
    Length(1, 60),
    Matches(/^[^\u0000\uD800-\uDFFF]+(?![\s\S])/u)
  );
}

export class UpdateOwnProfileDto {
  @DisplayNameField()
  displayName!: string;
}

export class OwnProfileDto {
  @ApiProperty({ format: "uuid" })
  id!: string;

  @ApiProperty({ format: "email", readOnly: true })
  email!: string;

  @ApiProperty()
  displayName!: string;

  @ApiProperty({
    description:
      "Opaque; changes with every new profile picture, null without one. The picture is at `GET /v1/profiles/{id}/avatar`.",
    type: String,
    nullable: true,
  })
  avatarVersion!: string | null;
}
