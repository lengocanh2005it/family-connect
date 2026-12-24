import {
  Body,
  Controller,
  Delete,
  Get,
  HttpCode,
  HttpStatus,
  Param,
  ParseUUIDPipe,
  Patch,
  Post,
  Query,
  Req,
  Res,
  UseGuards,
} from "@nestjs/common";
import {
  ApiBadRequestResponse,
  ApiBearerAuth,
  ApiBody,
  ApiConflictResponse,
  ApiCreatedResponse,
  ApiForbiddenResponse,
  ApiHeader,
  ApiNoContentResponse,
  ApiNotFoundResponse,
  ApiOkResponse,
  ApiOperation,
  ApiParam,
  ApiResponse,
  ApiTags,
  ApiUnauthorizedResponse,
} from "@nestjs/swagger";
import type { FastifyReply } from "fastify";
import { ErrorResponseDto } from "../../../shared/error-response.dto.js";
import { avatarVersion } from "../../../shared/avatar-version.js";
import { JwtAuthGuard } from "../../auth/presentation/jwt-auth.guard.js";
import { CreateCommentUseCase } from "../application/create-comment.use-case.js";
import { CreateMomentUseCase } from "../application/create-moment.use-case.js";
import { DeleteCommentUseCase } from "../application/delete-comment.use-case.js";
import { DeleteMomentUseCase } from "../application/delete-moment.use-case.js";
import { ListFamilyMomentsUseCase } from "../application/list-family-moments.use-case.js";
import { ListMomentCommentsUseCase } from "../application/list-moment-comments.use-case.js";
import type {
  CommentRecord,
  MomentRecord,
} from "../application/moment.repository.js";
import { UpdateCommentUseCase } from "../application/update-comment.use-case.js";
import { UpdateMomentUseCase } from "../application/update-moment.use-case.js";
import {
  CommentPageResponseDto,
  CommentResponseDto,
} from "./dto/comment-response.dto.js";
import { CreateCommentDto } from "./dto/create-comment.dto.js";
import { CreateMomentDto } from "./dto/create-moment.dto.js";
import { ListCommentsQueryDto } from "./dto/list-comments-query.dto.js";
import { ListMomentsQueryDto } from "./dto/list-moments-query.dto.js";
import {
  MomentPageResponseDto,
  MomentResponseDto,
} from "./dto/moment-response.dto.js";
import { UpdateCommentDto } from "./dto/update-comment.dto.js";
import { UpdateMomentDto } from "./dto/update-moment.dto.js";

type AuthenticatedRequest = { userId: string };

const badRequest = {
  type: ErrorResponseDto,
  description: "VALIDATION_FAILED – invalid input.",
  example: { code: "VALIDATION_FAILED", message: "Validation failed" },
};
const notFound = {
  type: ErrorResponseDto,
  description: "NOT_FOUND – resource missing or caller is not a family member.",
  example: { code: "NOT_FOUND", message: "Not found" },
};
const forbidden = {
  type: ErrorResponseDto,
  description: "FORBIDDEN – caller is not the author.",
  example: { code: "FORBIDDEN", message: "Only the author can modify this" },
};

export function toMomentDto(record: MomentRecord): MomentResponseDto {
  return {
    id: record.id,
    familyId: record.familyId,
    authorId: record.authorId,
    requestId: record.requestId,
    author: {
      id: record.author.id,
      displayName: record.author.displayName,
      avatarPath: avatarVersion(record.author.avatarPath),
    },
    caption: record.caption,
    placeName: record.placeName,
    lat: record.lat,
    lon: record.lon,
    momentAt: record.momentAt.toISOString(),
    createdAt: record.createdAt.toISOString(),
    updatedAt: record.updatedAt.toISOString(),
    media: record.media.map((m) => ({
      id: m.id,
      mimeType: m.mimeType,
      sizeBytes: m.sizeBytes,
      sortOrder: m.sortOrder,
    })),
    commentCount: record.commentCount,
    reactionCounts: record.reactionCounts,
    myReaction: record.myReaction,
  };
}

function toCommentDto(record: CommentRecord): CommentResponseDto {
  return {
    id: record.id,
    momentId: record.momentId,
    authorId: record.authorId,
    author: {
      id: record.author.id,
      displayName: record.author.displayName,
      avatarPath: avatarVersion(record.author.avatarPath),
    },
    body: record.body,
    createdAt: record.createdAt.toISOString(),
    updatedAt: record.updatedAt.toISOString(),
  };
}

@ApiTags("moments")
@ApiBearerAuth()
@ApiHeader({
  name: "X-Client-Platform",
  required: true,
  schema: { type: "string", enum: ["android"] },
})
@ApiHeader({
  name: "X-Client-Version",
  required: true,
  description: "Android versionName.",
})
@ApiUnauthorizedResponse({
  type: ErrorResponseDto,
  example: { code: "UNAUTHORIZED", message: "Unauthorized" },
})
@ApiResponse({
  status: 426,
  type: ErrorResponseDto,
  example: {
    code: "APP_UPDATE_REQUIRED",
    message: "Minimum supported version is 1.0.0",
  },
})
@UseGuards(JwtAuthGuard)
@Controller()
export class MomentsController {
  constructor(
    private readonly createMomentUseCase: CreateMomentUseCase,
    private readonly updateMomentUseCase: UpdateMomentUseCase,
    private readonly deleteMomentUseCase: DeleteMomentUseCase,
    private readonly listMomentsUseCase: ListFamilyMomentsUseCase,
    private readonly createCommentUseCase: CreateCommentUseCase,
    private readonly updateCommentUseCase: UpdateCommentUseCase,
    private readonly deleteCommentUseCase: DeleteCommentUseCase,
    private readonly listCommentsUseCase: ListMomentCommentsUseCase
  ) {}

  @Post("families/:id/moments")
  @ApiOperation({
    summary: "Create a Moment in a Family",
    description:
      "Idempotent by (authorId, requestId). Validates that attached mediaIds belong to the same family and uploader.",
  })
  @ApiParam({ name: "id", description: "Family ID", format: "uuid" })
  @ApiBody({ type: CreateMomentDto })
  @ApiCreatedResponse({ type: MomentResponseDto })
  @ApiOkResponse({
    type: MomentResponseDto,
    description: "Existing Moment returned for a matching idempotent retry.",
  })
  @ApiBadRequestResponse(badRequest)
  @ApiForbiddenResponse(forbidden)
  @ApiNotFoundResponse(notFound)
  @ApiConflictResponse({
    type: ErrorResponseDto,
    example: { code: "CONFLICT", message: "Request ID was already used" },
  })
  async createMoment(
    @Param("id", ParseUUIDPipe) familyId: string,
    @Req() req: AuthenticatedRequest,
    @Body() body: CreateMomentDto,
    @Res({ passthrough: true }) reply: FastifyReply
  ): Promise<MomentResponseDto> {
    const result = await this.createMomentUseCase.execute({
      callerId: req.userId,
      familyId,
      requestId: body.requestId,
      caption: body.caption,
      mediaIds: body.mediaIds,
      placeName: body.placeName,
      lat: body.lat,
      lon: body.lon,
      momentAt: body.momentAt ? new Date(body.momentAt) : undefined,
    });
    reply.status(result.created ? HttpStatus.CREATED : HttpStatus.OK);
    return toMomentDto(result.moment);
  }

  @Get("families/:id/moments")
  @ApiOperation({
    summary: "List Family Moments feed (cursor pagination)",
    description:
      "Returns non-deleted moments newest-first. Outsiders receive 404.",
  })
  @ApiParam({ name: "id", description: "Family ID", format: "uuid" })
  @ApiOkResponse({ type: MomentPageResponseDto })
  @ApiBadRequestResponse(badRequest)
  @ApiNotFoundResponse(notFound)
  async listMoments(
    @Param("id", ParseUUIDPipe) familyId: string,
    @Req() req: AuthenticatedRequest,
    @Query() query: ListMomentsQueryDto
  ): Promise<MomentPageResponseDto> {
    const page = await this.listMomentsUseCase.execute({
      callerId: req.userId,
      familyId,
      cursor: query.cursor,
      limit: query.limit,
    });
    return {
      items: page.items.map(toMomentDto),
      nextCursor: page.nextCursor,
    };
  }

  @Patch("moments/:id")
  @ApiOperation({
    summary: "Edit a Moment (author only)",
    description:
      "Author edits their own moment. Other family members receive 403; outsiders receive 404.",
  })
  @ApiParam({ name: "id", description: "Moment ID", format: "uuid" })
  @ApiBody({ type: UpdateMomentDto })
  @ApiOkResponse({ type: MomentResponseDto })
  @ApiBadRequestResponse(badRequest)
  @ApiForbiddenResponse(forbidden)
  @ApiNotFoundResponse(notFound)
  async updateMoment(
    @Param("id", ParseUUIDPipe) momentId: string,
    @Req() req: AuthenticatedRequest,
    @Body() body: UpdateMomentDto
  ): Promise<MomentResponseDto> {
    const updated = await this.updateMomentUseCase.execute({
      callerId: req.userId,
      momentId,
      caption: body.caption,
      placeName: body.placeName,
      lat: body.lat,
      lon: body.lon,
      momentAt: body.momentAt ? new Date(body.momentAt) : undefined,
    });
    return toMomentDto(updated);
  }

  @Delete("moments/:id")
  @HttpCode(HttpStatus.NO_CONTENT)
  @ApiOperation({
    summary: "Soft-delete a Moment (author only)",
    description:
      "Marks the moment deletedAt. Other family members receive 403; outsiders receive 404.",
  })
  @ApiParam({ name: "id", description: "Moment ID", format: "uuid" })
  @ApiNoContentResponse({ description: "Moment soft-deleted." })
  @ApiBadRequestResponse(badRequest)
  @ApiForbiddenResponse(forbidden)
  @ApiNotFoundResponse(notFound)
  async deleteMoment(
    @Param("id", ParseUUIDPipe) momentId: string,
    @Req() req: AuthenticatedRequest
  ): Promise<void> {
    await this.deleteMomentUseCase.execute({
      callerId: req.userId,
      momentId,
    });
  }

  @Post("moments/:id/comments")
  @HttpCode(HttpStatus.CREATED)
  @ApiOperation({
    summary: "Add a comment to a Moment",
    description:
      "Requires active membership in the moment's family. Outsiders receive 404.",
  })
  @ApiParam({ name: "id", description: "Moment ID", format: "uuid" })
  @ApiBody({ type: CreateCommentDto })
  @ApiCreatedResponse({ type: CommentResponseDto })
  @ApiBadRequestResponse(badRequest)
  @ApiNotFoundResponse(notFound)
  async createComment(
    @Param("id", ParseUUIDPipe) momentId: string,
    @Req() req: AuthenticatedRequest,
    @Body() body: CreateCommentDto
  ): Promise<CommentResponseDto> {
    const comment = await this.createCommentUseCase.execute({
      callerId: req.userId,
      momentId,
      body: body.body,
      clientCommentId: body.clientCommentId,
    });
    return toCommentDto(comment);
  }

  @Get("moments/:id/comments")
  @ApiOperation({
    summary: "List comments on a Moment (cursor pagination)",
    description: "Hides soft-deleted comments. Outsiders receive 404.",
  })
  @ApiParam({ name: "id", description: "Moment ID", format: "uuid" })
  @ApiOkResponse({ type: CommentPageResponseDto })
  @ApiBadRequestResponse(badRequest)
  @ApiNotFoundResponse(notFound)
  async listComments(
    @Param("id", ParseUUIDPipe) momentId: string,
    @Req() req: AuthenticatedRequest,
    @Query() query: ListCommentsQueryDto
  ): Promise<CommentPageResponseDto> {
    const page = await this.listCommentsUseCase.execute({
      callerId: req.userId,
      momentId,
      cursor: query.cursor,
      limit: query.limit,
    });
    return {
      items: page.items.map(toCommentDto),
      nextCursor: page.nextCursor,
    };
  }

  @Patch("comments/:id")
  @ApiOperation({
    summary: "Edit a comment (author only)",
    description: "Other family members receive 403; outsiders receive 404.",
  })
  @ApiParam({ name: "id", description: "Comment ID", format: "uuid" })
  @ApiBody({ type: UpdateCommentDto })
  @ApiOkResponse({ type: CommentResponseDto })
  @ApiBadRequestResponse(badRequest)
  @ApiForbiddenResponse(forbidden)
  @ApiNotFoundResponse(notFound)
  async updateComment(
    @Param("id", ParseUUIDPipe) commentId: string,
    @Req() req: AuthenticatedRequest,
    @Body() body: UpdateCommentDto
  ): Promise<CommentResponseDto> {
    const updated = await this.updateCommentUseCase.execute({
      callerId: req.userId,
      commentId,
      body: body.body,
    });
    return toCommentDto(updated);
  }

  @Delete("comments/:id")
  @HttpCode(HttpStatus.NO_CONTENT)
  @ApiOperation({
    summary: "Soft-delete a comment (author only)",
    description: "Other family members receive 403; outsiders receive 404.",
  })
  @ApiParam({ name: "id", description: "Comment ID", format: "uuid" })
  @ApiNoContentResponse({ description: "Comment soft-deleted." })
  @ApiBadRequestResponse(badRequest)
  @ApiForbiddenResponse(forbidden)
  @ApiNotFoundResponse(notFound)
  async deleteComment(
    @Param("id", ParseUUIDPipe) commentId: string,
    @Req() req: AuthenticatedRequest
  ): Promise<void> {
    await this.deleteCommentUseCase.execute({
      callerId: req.userId,
      commentId,
    });
  }
}
