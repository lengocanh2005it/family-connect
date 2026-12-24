import {
  Controller,
  Get,
  HttpCode,
  HttpStatus,
  Param,
  ParseUUIDPipe,
  Post,
  Req,
  Res,
  StreamableFile,
  UseGuards,
} from "@nestjs/common";
import {
  ApiBearerAuth,
  ApiBody,
  ApiConsumes,
  ApiOperation,
  ApiParam,
  ApiProduces,
  ApiResponse,
  ApiTags,
} from "@nestjs/swagger";
import type { FastifyReply, FastifyRequest } from "fastify";
import { ApiErrorResponses } from "../../../shared/api-error-responses.js";
import { JwtAuthGuard } from "../../auth/presentation/jwt-auth.guard.js";
import { GetMediaStreamUseCase } from "../application/get-media-stream.use-case.js";
import { UploadMediaUseCase } from "../application/upload-media.use-case.js";
import { MediaResponseDto } from "./dto/media-response.dto.js";
import { readImageUpload } from "./read-image-upload.js";

type AuthenticatedMultipartRequest = FastifyRequest & { userId: string };

@ApiTags("media")
@ApiBearerAuth()
@UseGuards(JwtAuthGuard)
@Controller()
export class MediaController {
  constructor(
    private readonly uploadMedia: UploadMediaUseCase,
    private readonly getMediaStream: GetMediaStreamUseCase
  ) {}

  /* POST /v1/families/:id/media */
  @Post("families/:id/media")
  @HttpCode(HttpStatus.CREATED)
  @ApiOperation({
    summary: "Upload a photo to private family storage (EXIF/GPS stripped)",
  })
  @ApiParam({ name: "id", description: "Family ID", format: "uuid" })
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
  @ApiResponse({
    status: 201,
    description: "Sanitized photo stored.",
    type: MediaResponseDto,
  })
  @ApiErrorResponses({
    400: "VALIDATION_FAILED – missing file, invalid Family ID, or unsupported image format.",
    401: "UNAUTHORIZED – missing or invalid token.",
    404: "NOT_FOUND – caller is not an active family member.",
    413: "PAYLOAD_TOO_LARGE – file exceeds 10 MB limit.",
  })
  async uploadFamilyMedia(
    @Req() req: AuthenticatedMultipartRequest,
    @Param("id", ParseUUIDPipe) familyId: string
  ): Promise<MediaResponseDto> {
    const buffer = await readImageUpload(req);
    const result = await this.uploadMedia.execute({
      callerId: req.userId,
      familyId,
      buffer,
    });

    const dto = new MediaResponseDto();
    dto.id = result.id;
    dto.familyId = result.familyId;
    dto.uploaderId = result.uploaderId;
    dto.mimeType = result.mimeType;
    dto.sizeBytes = result.sizeBytes;
    dto.width = result.width;
    dto.height = result.height;
    dto.createdAt = result.createdAt.toISOString();
    return dto;
  }

  /* GET /v1/media/:id */
  @Get("media/:id")
  @ApiOperation({
    summary: "Stream a private family media object",
  })
  @ApiParam({ name: "id", description: "Media ID", format: "uuid" })
  @ApiProduces("image/jpeg", "image/png", "image/webp")
  @ApiResponse({
    status: 200,
    description: "Authenticated binary image stream.",
    schema: { type: "string", format: "binary" },
  })
  @ApiErrorResponses({
    400: "VALIDATION_FAILED – invalid Media ID.",
    401: "UNAUTHORIZED – missing or invalid token.",
    404: "NOT_FOUND – media does not exist or caller is not an active family member.",
  })
  async streamMedia(
    @Req() req: AuthenticatedMultipartRequest,
    @Param("id", ParseUUIDPipe) mediaId: string,
    @Res({ passthrough: true }) reply: FastifyReply
  ): Promise<StreamableFile> {
    const { stream, mimeType, sizeBytes } = await this.getMediaStream.execute({
      callerId: req.userId,
      mediaId,
    });

    reply.header("X-Content-Type-Options", "nosniff");
    reply.header("Cache-Control", "private, no-store");

    return new StreamableFile(stream, {
      type: mimeType,
      length: sizeBytes,
    });
  }
}
