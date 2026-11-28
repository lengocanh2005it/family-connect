import { ApiProperty } from "@nestjs/swagger";

const emailDescription = "Trimmed and lowercased before email validation.";

export class RegisterRequestDto {
  @ApiProperty({ description: emailDescription })
  email!: string;

  @ApiProperty({
    format: "password",
    writeOnly: true,
    minLength: 15,
    maxLength: 128,
    description:
      "15–128 Unicode code points. Spaces are preserved, and no character mix is required.",
  })
  password!: string;

  @ApiProperty({ description: "1–60 characters after trimming." })
  displayName!: string;
}

export class LoginRequestDto {
  @ApiProperty({ description: emailDescription })
  email!: string;

  @ApiProperty({ format: "password", writeOnly: true, minLength: 1 })
  password!: string;
}

export class RefreshTokenRequestDto {
  @ApiProperty({
    minLength: 1,
    writeOnly: true,
    description: "Opaque refresh token.",
  })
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
