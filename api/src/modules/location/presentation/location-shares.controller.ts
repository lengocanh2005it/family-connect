import {
  Body,
  Controller,
  HttpCode,
  HttpStatus,
  Param,
  ParseUUIDPipe,
  Patch,
  Post,
  Put,
  Req,
  UseGuards,
} from "@nestjs/common";
import {
  ApiBearerAuth,
  ApiBody,
  ApiOperation,
  ApiParam,
  ApiResponse,
  ApiTags,
} from "@nestjs/swagger";
import { JwtAuthGuard } from "../../../modules/auth/presentation/jwt-auth.guard.js";
import { ErrorResponseDto } from "../../../shared/error-response.dto.js";
import { CreateShareDto } from "./dto/create-share.dto.js";
import { PublishLocationDto } from "./dto/publish-location.dto.js";
import { ShareResponseDto } from "./dto/share-response.dto.js";
import { UpdateShareDto } from "./dto/update-share.dto.js";
import { StartShareUseCase } from "../application/start-share.use-case.js";
import { StopShareUseCase } from "../application/stop-share.use-case.js";
import {
  UpdateShareUseCase,
  type VisibilityMode,
} from "../application/update-share.use-case.js";
import { PublishLocationUseCase } from "../application/publish-location.use-case.js";
import type { ShareRecord } from "../application/location-share.repository.js";

type AuthenticatedRequest = { userId: string };

function toDto(record: ShareRecord): ShareResponseDto {
  const dto = new ShareResponseDto();
  dto.id = record.id;
  dto.familyId = record.familyId;
  dto.ownerUserId = record.ownerUserId;
  dto.state = record.state;
  dto.visibilityMode = record.visibilityMode;
  dto.startedAt = record.startedAt.toISOString();
  dto.expiresAt = record.expiresAt.toISOString();
  dto.revokedAt = record.revokedAt?.toISOString() ?? null;
  dto.recipients = record.recipients;
  return dto;
}

@ApiTags("location-shares")
@ApiBearerAuth()
@UseGuards(JwtAuthGuard)
@Controller("shares")
export class LocationSharesController {
  constructor(
    private readonly startShare: StartShareUseCase,
    private readonly stopShare: StopShareUseCase,
    private readonly updateShareUseCase: UpdateShareUseCase,
    private readonly publishLocation: PublishLocationUseCase
  ) {}

  /* POST /v1/shares */
  @Post()
  @HttpCode(HttpStatus.CREATED)
  @ApiOperation({
    summary: "Start sharing your location with a family",
    description:
      "commandId belongs to the caller. A retry with the same commandId and the same familyId, expiry and recipients returns the original share with 201, even after it stopped or expired. " +
      "If the caller is no longer an active member of the share's family, the retry returns 404 before the body is compared. A changed body returns 409 COMMAND_ID_CONFLICT.",
  })
  @ApiBody({ type: CreateShareDto })
  @ApiResponse({
    status: 201,
    description:
      "Share created, or the original share for a matching commandId retry.",
    type: ShareResponseDto,
  })
  @ApiResponse({
    status: 400,
    description:
      "VALIDATION_FAILED – invalid input or expiry is not in the future.",
    type: ErrorResponseDto,
  })
  @ApiResponse({
    status: 401,
    description: "Missing or invalid token.",
    type: ErrorResponseDto,
  })
  @ApiResponse({
    status: 404,
    description:
      "NOT_FOUND – caller is not an active family member, a recipient is not in the family, or the commandId belongs to another user.",
    type: ErrorResponseDto,
  })
  @ApiResponse({
    status: 409,
    description:
      "COMMAND_ID_CONFLICT – the commandId was used with a different familyId, expiry or recipients.",
    type: ErrorResponseDto,
    example: {
      code: "COMMAND_ID_CONFLICT",
      message: "Command ID was used with a different request",
    },
  })
  async createShare(
    @Req() req: AuthenticatedRequest,
    @Body() dto: CreateShareDto
  ): Promise<ShareResponseDto> {
    const record = await this.startShare.execute({
      callerId: req.userId,
      familyId: dto.familyId,
      expiresAt: dto.expiry,
      commandId: dto.commandId,
      recipients: dto.recipients,
    });
    return toDto(record);
  }

  /* PATCH /v1/shares/:id */
  @Patch(":id")
  @ApiOperation({ summary: "Update visibility or recipients of a share" })
  @ApiParam({ name: "id", description: "Share ID", format: "uuid" })
  @ApiBody({ type: UpdateShareDto })
  @ApiResponse({
    status: 200,
    description: "Share updated.",
    type: ShareResponseDto,
  })
  @ApiResponse({
    status: 400,
    description: "VALIDATION_FAILED – invalid share ID or update payload.",
    type: ErrorResponseDto,
  })
  @ApiResponse({
    status: 401,
    description: "Missing or invalid token.",
    type: ErrorResponseDto,
  })
  @ApiResponse({
    status: 404,
    description:
      "NOT_FOUND – share, caller membership, or recipient not found.",
    type: ErrorResponseDto,
  })
  @ApiResponse({
    status: 410,
    description: "GONE – share has been revoked or has expired.",
    type: ErrorResponseDto,
  })
  async updateShare(
    @Req() req: AuthenticatedRequest,
    @Param("id", ParseUUIDPipe) id: string,
    @Body() dto: UpdateShareDto
  ): Promise<ShareResponseDto> {
    const record = await this.updateShareUseCase.execute({
      callerId: req.userId,
      shareId: id,
      visibilityMode: dto.visibilityMode as VisibilityMode | undefined,
      recipients: dto.recipients,
    });
    return toDto(record);
  }

  /* PUT /v1/shares/:id/location */
  @Put(":id/location")
  @HttpCode(HttpStatus.NO_CONTENT)
  @ApiOperation({ summary: "Push a location sample to an active share" })
  @ApiParam({ name: "id", description: "Share ID", format: "uuid" })
  @ApiBody({ type: PublishLocationDto })
  @ApiResponse({
    status: 204,
    description: "Sample accepted or ignored as a duplicate or stale sequence.",
  })
  @ApiResponse({
    status: 400,
    description: "VALIDATION_FAILED – invalid share ID or sample data.",
    type: ErrorResponseDto,
  })
  @ApiResponse({
    status: 401,
    description: "Missing or invalid token.",
    type: ErrorResponseDto,
  })
  @ApiResponse({
    status: 404,
    description: "NOT_FOUND – the share is missing or belongs to someone else.",
    type: ErrorResponseDto,
  })
  @ApiResponse({
    status: 410,
    description: "GONE – the share was revoked or has expired.",
    type: ErrorResponseDto,
  })
  async publishLocationHandler(
    @Req() req: AuthenticatedRequest,
    @Param("id", ParseUUIDPipe) id: string,
    @Body() dto: PublishLocationDto
  ): Promise<void> {
    // Returns null (stale/dedup) or SampleRecord; either way response is 204.
    await this.publishLocation.execute({
      callerId: req.userId,
      shareId: id,
      clientSampleId: dto.sampleId,
      seq: dto.seq,
      lat: dto.lat,
      lon: dto.lon,
      accuracyM: dto.accuracy,
      capturedAt: dto.capturedAt,
      batteryPct: dto.batteryPct,
    });
  }

  /* POST /v1/shares/:id/stop */
  @Post(":id/stop")
  @HttpCode(HttpStatus.NO_CONTENT)
  @ApiOperation({
    summary: "Stop sharing your location (idempotent)",
    description:
      "Revokes the active share.  If the share is already stopped or expired, " +
      "the call succeeds silently (204) with no error.",
  })
  @ApiParam({ name: "id", description: "Share ID", format: "uuid" })
  @ApiResponse({
    status: 204,
    description: "Share stopped (or was already stopped – idempotent).",
  })
  @ApiResponse({
    status: 400,
    description: "VALIDATION_FAILED – the share ID is not a UUID.",
    type: ErrorResponseDto,
  })
  @ApiResponse({
    status: 401,
    description: "Missing or invalid token.",
    type: ErrorResponseDto,
  })
  @ApiResponse({
    status: 404,
    description: "NOT_FOUND – share does not exist or belongs to another user.",
    type: ErrorResponseDto,
  })
  async stopShareHandler(
    @Req() req: AuthenticatedRequest,
    @Param("id", ParseUUIDPipe) id: string
  ): Promise<void> {
    await this.stopShare.execute({
      callerId: req.userId,
      shareId: id,
    });
  }
}
