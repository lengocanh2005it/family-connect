import {
  Controller,
  Get,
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
import {
  PayloadTooLargeError,
  UnsupportedMediaTypeError,
  ValidationError,
} from "../../../shared/domain-error.js";
import { ErrorResponseDto } from "../../../shared/error-response.dto.js";
import { JwtAuthGuard } from "../../auth/presentation/jwt-auth.guard.js";
import { GetMediaUseCase } from "../application/get-media.use-case.js";
import type { MediaRecord } from "../application/media.ports.js";
import {
  MAX_MEDIA_BYTES,
  UploadMediaUseCase,
} from "../application/upload-media.use-case.js";
import { MediaResponseDto } from "./dto/media-response.dto.js";

type AuthenticatedRequest = FastifyRequest & { userId: string };

const errors = {
  400: "VALIDATION_FAILED – bad id, or no file part.",
  401: "Missing or invalid token.",
  404: "NOT_FOUND – unknown id, or the caller is not a member of the family.",
};

function toDto(media: MediaRecord): MediaResponseDto {
  return {
    id: media.id,
    familyId: media.familyId,
    uploaderId: media.uploaderId,
    mimeType: media.mimeType,
    sizeBytes: media.sizeBytes,
    width: media.width,
    height: media.height,
    createdAt: media.createdAt.toISOString(),
  };
}

// @fastify/multipart errors carry an HTTP status; map them to the envelope.
function toDomainError(error: unknown): unknown {
  const status = (error as { statusCode?: number } | null)?.statusCode;
  if (status === 413)
    return new PayloadTooLargeError("Photo is larger than 10 MB");
  if (status !== undefined && status >= 400 && status < 500)
    return new ValidationError("Malformed multipart body");
  return error;
}

/** Reads the single file part, stopping at the 10 MB cap. */
async function readPhoto(req: FastifyRequest): Promise<Uint8Array> {
  if (!req.isMultipart())
    throw new UnsupportedMediaTypeError(
      "Send the photo as multipart/form-data"
    );
  try {
    const part = await req.file({ limits: { fileSize: MAX_MEDIA_BYTES } });
    if (!part) throw new ValidationError("Missing file part");
    return await part.toBuffer();
  } catch (error) {
    throw toDomainError(error);
  }
}

@ApiTags("media")
@ApiBearerAuth()
@UseGuards(JwtAuthGuard)
@Controller()
export class MediaController {
  constructor(
    private readonly uploadMedia: UploadMediaUseCase,
    private readonly getMedia: GetMediaUseCase
  ) {}

  /* POST /v1/families/:id/media */
  @Post("families/:id/media")
  @ApiOperation({
    summary: "Upload a photo to the family's private storage",
    description:
      "Multipart body with one `file` part, at most 10 MB. The type is detected from the bytes (JPEG, PNG or WebP); the part's Content-Type and file name are ignored. The photo is re-encoded so EXIF, GPS and all other metadata are removed before it is stored under a random name. There is no public URL: read it back with GET /v1/media/{id}.",
  })
  @ApiParam({ name: "id", description: "Family ID", format: "uuid" })
  @ApiConsumes("multipart/form-data")
  @ApiBody({
    schema: {
      type: "object",
      required: ["file"],
      properties: { file: { type: "string", format: "binary" } },
    },
  })
  @ApiResponse({ status: 201, type: MediaResponseDto })
  @ApiResponse({
    status: 400,
    description: errors[400],
    type: ErrorResponseDto,
  })
  @ApiResponse({
    status: 401,
    description: errors[401],
    type: ErrorResponseDto,
  })
  @ApiResponse({
    status: 404,
    description: errors[404],
    type: ErrorResponseDto,
  })
  @ApiResponse({
    status: 413,
    description: "PAYLOAD_TOO_LARGE – the file is over 10 MB.",
    type: ErrorResponseDto,
  })
  @ApiResponse({
    status: 415,
    description:
      "UNSUPPORTED_MEDIA_TYPE – not multipart, or the bytes are not a decodable JPEG, PNG or WebP.",
    type: ErrorResponseDto,
  })
  async upload(
    @Req() req: AuthenticatedRequest,
    @Param("id", ParseUUIDPipe) familyId: string
  ): Promise<MediaResponseDto> {
    const bytes = await readPhoto(req);
    const media = await this.uploadMedia.execute({
      callerId: req.userId,
      familyId,
      bytes,
    });
    return toDto(media);
  }

  /* GET /v1/media/:id */
  @Get("media/:id")
  @ApiOperation({
    summary: "Download a family photo",
    description:
      "Streams the stored photo to an active member of the family it was uploaded to. Anyone else gets 404, the same as for an unknown id.",
  })
  @ApiParam({ name: "id", description: "Media ID", format: "uuid" })
  @ApiProduces("image/jpeg", "image/png", "image/webp")
  @ApiResponse({
    status: 200,
    description: "The photo bytes.",
    schema: { type: "string", format: "binary" },
  })
  @ApiResponse({
    status: 400,
    description: errors[400],
    type: ErrorResponseDto,
  })
  @ApiResponse({
    status: 401,
    description: errors[401],
    type: ErrorResponseDto,
  })
  @ApiResponse({
    status: 404,
    description: errors[404],
    type: ErrorResponseDto,
  })
  async download(
    @Req() req: AuthenticatedRequest,
    @Param("id", ParseUUIDPipe) mediaId: string,
    @Res({ passthrough: true }) reply: FastifyReply
  ): Promise<StreamableFile> {
    const media = await this.getMedia.execute(req.userId, mediaId);
    // Access is re-checked on every request; a removed member must not be
    // served a cached copy by a shared cache.
    reply.header("Cache-Control", "private, no-store");
    reply.header("X-Content-Type-Options", "nosniff");
    return new StreamableFile(media.content, {
      type: media.mimeType,
      length: media.sizeBytes,
    });
  }
}
