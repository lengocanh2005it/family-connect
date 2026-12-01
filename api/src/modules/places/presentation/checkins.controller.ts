import {
  applyDecorators,
  Body,
  Controller,
  Get,
  Param,
  ParseUUIDPipe,
  Post,
  Query,
  Req,
  Res,
  UseGuards,
} from "@nestjs/common";
import {
  ApiBearerAuth,
  ApiCreatedResponse,
  ApiOkResponse,
  ApiOperation,
  ApiParam,
  ApiResponse,
  ApiTags,
} from "@nestjs/swagger";
import type { FastifyReply } from "fastify";
import { ErrorResponseDto } from "../../../shared/error-response.dto.js";
import { JwtAuthGuard } from "../../auth/presentation/jwt-auth.guard.js";
import type { CheckinWithPlace } from "../application/checkin.repository.js";
import { CheckinsUseCases } from "../application/checkins.use-cases.js";
import {
  CheckinPageResponseDto,
  CheckinResponseDto,
  CreateCheckinDto,
  ListCheckinsQueryDto,
} from "./dto/checkin.dto.js";

type AuthenticatedRequest = { userId: string };

const Errors = (errors: Record<number, string>) =>
  applyDecorators(
    ...Object.entries(errors).map(([status, description]) =>
      ApiResponse({
        status: Number(status),
        description,
        type: ErrorResponseDto,
      })
    )
  );

const NOT_FOUND =
  "NOT_FOUND: no such family or place, the caller is not an active member, or the place is another member's PRIVATE place.";

const toDto = (entry: CheckinWithPlace): CheckinResponseDto => ({
  id: entry.id,
  familyId: entry.familyId,
  userId: entry.userId,
  placeId: entry.placeId,
  placeName: entry.placeName,
  requestId: entry.requestId,
  type: entry.type,
  source: entry.source,
  verification: entry.verification,
  createdAt: entry.createdAt.toISOString(),
});

@ApiTags("checkins")
@ApiBearerAuth()
@UseGuards(JwtAuthGuard)
@Controller("families/:id/checkins")
@ApiParam({ name: "id", description: "Family ID", format: "uuid" })
export class CheckinsController {
  constructor(private readonly checkins: CheckinsUseCases) {}

  @Post()
  @ApiOperation({
    summary: "Check in to or out of a saved place (F09)",
    description:
      "Idempotent by requestId. Source is always MANUAL; the server decides VERIFIED. A check-in at a SHARED place notifies the other active members (CHECKIN_CREATED); one at a PRIVATE place notifies nobody.",
  })
  @ApiCreatedResponse({ type: CheckinResponseDto })
  @ApiOkResponse({
    type: CheckinResponseDto,
    description: "A retry with the same requestId: the stored check-in.",
  })
  @Errors({
    400: "VALIDATION_FAILED.",
    401: "Missing or invalid token.",
    404: NOT_FOUND,
    409: "ALREADY_CHECKED_IN (IN while checked in here), NOT_CHECKED_IN (OUT while not checked in here) or REQUEST_ID_REUSED.",
  })
  async create(
    @Req() req: AuthenticatedRequest,
    @Param("id", ParseUUIDPipe) familyId: string,
    @Body() dto: CreateCheckinDto,
    @Res({ passthrough: true }) reply: FastifyReply
  ): Promise<CheckinResponseDto> {
    const { checkin, created } = await this.checkins.checkIn({
      callerId: req.userId,
      familyId,
      placeId: dto.placeId,
      requestId: dto.requestId,
      type: dto.type,
      fix: dto.fix && { ...dto.fix, capturedAt: new Date(dto.fix.capturedAt) },
    });
    reply.status(created ? 201 : 200);
    return toDto(checkin);
  }

  @Get()
  @ApiOperation({
    summary: "The family check-in timeline, newest first",
    description:
      "Check-ins at SHARED places, plus the caller's own at their PRIVATE places.",
  })
  @ApiOkResponse({ type: CheckinPageResponseDto })
  @Errors({
    400: "VALIDATION_FAILED, also for a cursor the server did not issue.",
    401: "Missing or invalid token.",
    404: "NOT_FOUND: no such family, or the caller is not an active member.",
  })
  async timeline(
    @Req() req: AuthenticatedRequest,
    @Param("id", ParseUUIDPipe) familyId: string,
    @Query() query: ListCheckinsQueryDto
  ): Promise<CheckinPageResponseDto> {
    const page = await this.checkins.timeline(req.userId, familyId, query);
    return { items: page.items.map(toDto), nextCursor: page.nextCursor };
  }
}
