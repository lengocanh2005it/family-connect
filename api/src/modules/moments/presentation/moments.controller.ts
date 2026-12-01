import {
  Body,
  Controller,
  Delete,
  Get,
  HttpCode,
  Param,
  Patch,
  Query,
  ParseUUIDPipe,
  Post,
  Req,
  Res,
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
import type { FastifyReply } from "fastify";
import { ErrorResponseDto } from "../../../shared/error-response.dto.js";
import { JwtAuthGuard } from "../../auth/presentation/jwt-auth.guard.js";
import { CreateMomentUseCase } from "../application/create-moment.use-case.js";
import {
  DeleteMomentUseCase,
  EditMomentUseCase,
} from "../application/moment-author.use-cases.js";
import {
  GetMomentUseCase,
  ListFeedUseCase,
} from "../application/moment-reads.use-cases.js";
import { CreateMomentDto } from "./dto/create-moment.dto.js";
import {
  FeedPageDto,
  FeedQueryDto,
  UpdateMomentDto,
} from "./dto/moment-feed.dto.js";
import { MomentResponseDto, toMomentDto } from "./dto/moment-response.dto.js";

type AuthenticatedRequest = { userId: string };

export const momentErrors = {
  400: {
    status: 400,
    type: ErrorResponseDto,
    description: "VALIDATION_FAILED",
  },
  401: { status: 401, type: ErrorResponseDto, description: "UNAUTHORIZED" },
  404: {
    status: 404,
    type: ErrorResponseDto,
    description:
      "NOT_FOUND – unknown id, or the caller is not an active member of the family. The same body in every case.",
  },
} as const;

@ApiTags("moments")
@ApiBearerAuth()
@ApiResponse(momentErrors[401])
@UseGuards(JwtAuthGuard)
@Controller()
export class MomentsController {
  constructor(
    private readonly createMoment: CreateMomentUseCase,
    private readonly listFeed: ListFeedUseCase,
    private readonly getMoment: GetMomentUseCase,
    private readonly editMoment: EditMomentUseCase,
    private readonly deleteMoment: DeleteMomentUseCase
  ) {}

  @Post("families/:id/moments")
  @ApiOperation({
    summary: "Post a moment with photos, caption and an optional place",
    description:
      "Upload each photo first with POST /v1/families/{id}/media. Idempotent by requestId: a retry returns the first moment with 200 and creates nothing. The place is whatever the author chose; it is stored as given and never marked verified.",
  })
  @ApiParam({ name: "id", description: "Family ID", format: "uuid" })
  @ApiBody({ type: CreateMomentDto })
  @ApiResponse({ status: 201, type: MomentResponseDto })
  @ApiResponse({
    status: 200,
    type: MomentResponseDto,
    description: "The existing moment for a retried requestId.",
  })
  @ApiResponse({
    ...momentErrors[400],
    description:
      "VALIDATION_FAILED – bad body, lat without lon, or momentAt more than 5 minutes ahead.",
  })
  @ApiResponse({
    ...momentErrors[404],
    description:
      "NOT_FOUND – not an active member, a photo that is not the caller's upload to this family, or a retry of a deleted moment.",
  })
  @ApiResponse({
    status: 409,
    type: ErrorResponseDto,
    description:
      "REQUEST_ID_CONFLICT – the requestId was used for another family or other photos. MEDIA_ALREADY_ATTACHED – a photo belongs to another moment.",
  })
  async create(
    @Req() request: AuthenticatedRequest,
    @Param("id", ParseUUIDPipe) familyId: string,
    @Body() body: CreateMomentDto,
    @Res({ passthrough: true }) reply: FastifyReply
  ): Promise<MomentResponseDto> {
    const { moment, created } = await this.createMoment.execute({
      callerId: request.userId,
      familyId,
      requestId: body.requestId,
      mediaIds: body.mediaIds,
      caption: body.caption,
      place: body.place,
      momentAt:
        body.momentAt === undefined ? undefined : new Date(body.momentAt),
    });
    reply.status(created ? 201 : 200);
    return toMomentDto(moment, request.userId);
  }

  @Get("families/:id/moments")
  @ApiOperation({
    summary: "The family feed, newest first",
    description:
      "Cursor-paginated. Only active members of the family can read it; deleted moments are left out.",
  })
  @ApiParam({ name: "id", description: "Family ID", format: "uuid" })
  @ApiResponse({ status: 200, type: FeedPageDto })
  @ApiResponse({
    ...momentErrors[400],
    description: "VALIDATION_FAILED – bad id, limit or cursor.",
  })
  @ApiResponse(momentErrors[404])
  async feed(
    @Req() request: AuthenticatedRequest,
    @Param("id", ParseUUIDPipe) familyId: string,
    @Query() query: FeedQueryDto
  ): Promise<FeedPageDto> {
    const page = await this.listFeed.execute(request.userId, familyId, query);
    return {
      items: page.items.map((m) => toMomentDto(m, request.userId)),
      nextCursor: page.nextCursor,
    };
  }

  @Get("moments/:id")
  @ApiOperation({
    summary: "One moment",
    description: "404 once the moment is deleted, the same as an unknown id.",
  })
  @ApiParam({ name: "id", description: "Moment ID", format: "uuid" })
  @ApiResponse({ status: 200, type: MomentResponseDto })
  @ApiResponse(momentErrors[400])
  @ApiResponse(momentErrors[404])
  async get(
    @Req() request: AuthenticatedRequest,
    @Param("id", ParseUUIDPipe) momentId: string
  ): Promise<MomentResponseDto> {
    return toMomentDto(
      await this.getMoment.execute(request.userId, momentId),
      request.userId
    );
  }

  @Patch("moments/:id")
  @ApiOperation({
    summary: "Edit your own moment",
    description:
      "Caption, place and time. Omitted fields keep their value; photos cannot change.",
  })
  @ApiParam({ name: "id", description: "Moment ID", format: "uuid" })
  @ApiBody({ type: UpdateMomentDto })
  @ApiResponse({ status: 200, type: MomentResponseDto })
  @ApiResponse(momentErrors[400])
  @ApiResponse({
    status: 403,
    type: ErrorResponseDto,
    description: "FORBIDDEN – a family member who is not the author.",
  })
  @ApiResponse(momentErrors[404])
  async update(
    @Req() request: AuthenticatedRequest,
    @Param("id", ParseUUIDPipe) momentId: string,
    @Body() body: UpdateMomentDto
  ): Promise<MomentResponseDto> {
    const moment = await this.editMoment.execute(request.userId, momentId, {
      caption: body.caption,
      place: body.place,
      momentAt:
        body.momentAt === undefined ? undefined : new Date(body.momentAt),
    });
    return toMomentDto(moment, request.userId);
  }

  @Delete("moments/:id")
  @HttpCode(204)
  @ApiOperation({
    summary: "Delete your own moment",
    description:
      "Soft delete. The moment leaves the feed and its photos answer 404 to everyone.",
  })
  @ApiParam({ name: "id", description: "Moment ID", format: "uuid" })
  @ApiResponse({ status: 204, description: "Deleted." })
  @ApiResponse(momentErrors[400])
  @ApiResponse({
    status: 403,
    type: ErrorResponseDto,
    description: "FORBIDDEN – a family member who is not the author.",
  })
  @ApiResponse(momentErrors[404])
  async remove(
    @Req() request: AuthenticatedRequest,
    @Param("id", ParseUUIDPipe) momentId: string
  ): Promise<void> {
    await this.deleteMoment.execute(request.userId, momentId);
  }
}
