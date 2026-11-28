import { ApiProperty } from "@nestjs/swagger";
import { Transform } from "class-transformer";
import { IsEmail, IsString, Length, Matches } from "class-validator";

const emailDescription = "Trimmed and lowercased before email validation.";
const normalizeEmail = ({ value }: { value: unknown }) =>
  typeof value === "string" ? value.trim().toLowerCase() : value;
// A 32-byte value leaves two zero padding bits in the last Base64URL character.
const refreshTokenPattern = /^[A-Za-z0-9_-]{42}[AEIMQUYcgkosw048](?![\s\S])/;

export class RegisterRequestDto {
  @ApiProperty({ description: emailDescription })
  @Transform(normalizeEmail)
  @IsEmail()
  email!: string;

  @ApiProperty({
    format: "password",
    writeOnly: true,
    minLength: 15,
    maxLength: 128,
    description:
      "15–128 Unicode code points. Spaces are preserved, and no character mix is required.",
  })
  @IsString()
  @Matches(/^[^\uD800-\uDFFF]{15,128}(?![\s\S])/u)
  password!: string;

  @ApiProperty({ description: "1–60 characters after trimming." })
  @Transform(({ value }: { value: unknown }) =>
    typeof value === "string" ? value.trim() : value
  )
  @IsString()
  @Length(1, 60)
  @Matches(/^[^\u0000\uD800-\uDFFF]+(?![\s\S])/u)
  displayName!: string;
}

export class LoginRequestDto {
  @ApiProperty({ description: emailDescription })
  @Transform(normalizeEmail)
  @IsEmail()
  email!: string;

  @ApiProperty({ format: "password", writeOnly: true, minLength: 1 })
  @IsString()
  @Matches(/^[^\uD800-\uDFFF]+(?![\s\S])/u)
  password!: string;
}

export class RefreshTokenRequestDto {
  @ApiProperty({
    writeOnly: true,
    description:
      "Opaque refresh token returned by login or refresh. Send it unchanged.",
  })
  @IsString()
  @Matches(refreshTokenPattern)
  refreshToken!: string;
}

export class RegisteredProfileDto {
  @ApiProperty({ format: "uuid" })
  id!: string;
}

export class AuthTokensDto {
  @ApiProperty({ description: "JWT for the Authorization Bearer header." })
  accessToken!: string;

  @ApiProperty({ description: "Opaque refresh token for this Auth Session." })
  refreshToken!: string;

  @ApiProperty({
    type: "integer",
    minimum: 1,
    maximum: 900,
    description:
      "Access token lifetime in seconds from issuance, capped by the Auth Session deadline.",
  })
  expiresIn!: number;
}
