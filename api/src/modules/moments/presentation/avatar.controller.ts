import {
  Controller,
  Delete,
  Get,
  HttpCode,
  HttpStatus,
  Param,
  ParseUUIDPipe,
  Put,
  Req,
  Res,
  StreamableFile,
  UseGuards,
} from "@nestjs/common";
import {
  ApiBearerAuth,
  ApiBody,
  ApiConsumes,
  ApiNoContentResponse,
  ApiOkResponse,
  ApiOperation,
  ApiParam,
  ApiProduces,
  ApiProperty,
  ApiTags,
} from "@nestjs/swagger";
import type { FastifyReply, FastifyRequest } from "fastify";
import { ApiErrorResponses } from "../../../shared/api-error-responses.js";
import { JwtAuthGuard } from "../../auth/presentation/jwt-auth.guard.js";
import {
  AVATAR_MIME_TYPE,
  GetAvatarUseCase,
  RemoveAvatarUseCase,
  SetAvatarUseCase,
} from "../application/avatar.use-cases.js";
import { readImageUpload } from "./read-image-upload.js";

type AuthenticatedRequest = FastifyRequest & { userId: string };

export class AvatarVersionDto {
  @ApiProperty({
    description: "Opaque; changes with every new profile picture.",
  })
  avatarVersion!: string;
}

@ApiTags("profile")
@ApiBearerAuth()
@UseGuards(JwtAuthGuard)
@Controller()
export class AvatarController {
  constructor(
    private readonly setAvatar: SetAvatarUseCase,
    private readonly removeAvatar: RemoveAvatarUseCase,
    private readonly getAvatar: GetAvatarUseCase
  ) {}

  /* PUT /v1/me/avatar */
  @Put("me/avatar")
  @ApiOperation({
    summary:
      "Set the caller's profile picture (EXIF/GPS stripped, cropped to a 512 px square)",
  })
  @ApiConsumes("multipart/form-data")
  @ApiBody({
    schema: {
      type: "object",
      required: ["file"],
      properties: {
        file: {
          type: "string",
          format: "binary",
          description: "JPEG, PNG, or WebP image (max 10 MB).",
        },
      },
    },
  })
  @ApiOkResponse({ type: AvatarVersionDto })
  @ApiErrorResponses({
    400: "VALIDATION_FAILED – missing file or unsupported image format.",
    401: "UNAUTHORIZED – missing or invalid token.",
    413: "PAYLOAD_TOO_LARGE – file exceeds 10 MB limit.",
  })
  async set(@Req() req: AuthenticatedRequest): Promise<AvatarVersionDto> {
    const buffer = await readImageUpload(req);
    return { avatarVersion: await this.setAvatar.execute(req.userId, buffer) };
  }

  /* DELETE /v1/me/avatar */
  @Delete("me/avatar")
  @HttpCode(HttpStatus.NO_CONTENT)
  @ApiOperation({ summary: "Remove the caller's profile picture" })
  @ApiNoContentResponse({ description: "Removed, or there was none." })
  @ApiErrorResponses({ 401: "UNAUTHORIZED – missing or invalid token." })
  async remove(@Req() req: AuthenticatedRequest): Promise<void> {
    await this.removeAvatar.execute(req.userId);
  }

  /* GET /v1/profiles/:id/avatar */
  @Get("profiles/:id/avatar")
  @ApiOperation({
    summary: "Stream the profile picture of the caller or a Family member",
  })
  @ApiParam({ name: "id", description: "Profile ID", format: "uuid" })
  @ApiProduces(AVATAR_MIME_TYPE)
  @ApiOkResponse({
    description: "Authenticated binary image stream.",
    schema: { type: "string", format: "binary" },
  })
  @ApiErrorResponses({
    400: "VALIDATION_FAILED – invalid Profile ID.",
    401: "UNAUTHORIZED – missing or invalid token.",
    404: "NOT_FOUND – no picture, or the caller and the Profile are not active members of the same Family.",
  })
  async stream(
    @Req() req: AuthenticatedRequest,
    @Param("id", ParseUUIDPipe) profileId: string,
    @Res({ passthrough: true }) reply: FastifyReply
  ): Promise<StreamableFile> {
    const stream = await this.getAvatar.execute(req.userId, profileId);
    reply.header("X-Content-Type-Options", "nosniff");
    reply.header("Cache-Control", "private, no-store");
    return new StreamableFile(stream, { type: AVATAR_MIME_TYPE });
  }
}
