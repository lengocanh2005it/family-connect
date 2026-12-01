import {
  Body,
  Controller,
  Delete,
  Get,
  HttpCode,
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
import {
  AddCommentUseCase,
  DeleteCommentUseCase,
  EditCommentUseCase,
  ListCommentsUseCase,
} from "../application/comment.use-cases.js";
import {
  CommentPageDto,
  CommentResponseDto,
  CreateCommentDto,
  UpdateCommentDto,
  toCommentDto,
} from "./dto/comment.dto.js";
import { FeedQueryDto } from "./dto/moment-feed.dto.js";
import { momentErrors } from "./moments.controller.js";

type AuthenticatedRequest = { userId: string };

const notFound = {
  ...momentErrors[404],
  description:
    "NOT_FOUND – unknown or deleted moment or comment, or the caller is not an active member of the moment's family.",
};
const forbidden = {
  status: 403,
  type: ErrorResponseDto,
  description: "FORBIDDEN – a family member who did not write the comment.",
};
const momentParam = { name: "id", description: "Moment ID", format: "uuid" };
const commentParam = {
  name: "commentId",
  description: "Comment ID",
  format: "uuid",
};

@ApiTags("moments")
@ApiBearerAuth()
@ApiResponse(momentErrors[401])
@ApiResponse(momentErrors[400])
@ApiResponse(notFound)
@UseGuards(JwtAuthGuard)
@Controller("moments/:id/comments")
export class CommentsController {
  constructor(
    private readonly addComment: AddCommentUseCase,
    private readonly listComments: ListCommentsUseCase,
    private readonly editComment: EditCommentUseCase,
    private readonly deleteComment: DeleteCommentUseCase
  ) {}

  @Post()
  @ApiOperation({
    summary: "Comment on a moment",
    description:
      "Idempotent by requestId: a retry returns the first comment with 200 and adds nothing.",
  })
  @ApiParam(momentParam)
  @ApiBody({ type: CreateCommentDto })
  @ApiResponse({ status: 201, type: CommentResponseDto })
  @ApiResponse({
    status: 200,
    type: CommentResponseDto,
    description: "The existing comment for a retried requestId.",
  })
  @ApiResponse({
    status: 409,
    type: ErrorResponseDto,
    description:
      "REQUEST_ID_CONFLICT – the requestId was used for another comment.",
  })
  async create(
    @Req() request: AuthenticatedRequest,
    @Param("id", ParseUUIDPipe) momentId: string,
    @Body() body: CreateCommentDto,
    @Res({ passthrough: true }) reply: FastifyReply
  ): Promise<CommentResponseDto> {
    const { comment, created } = await this.addComment.execute({
      callerId: request.userId,
      momentId,
      requestId: body.requestId,
      body: body.body,
    });
    reply.status(created ? 201 : 200);
    return toCommentDto(comment);
  }

  @Get()
  @ApiOperation({ summary: "A moment's comments, oldest first" })
  @ApiParam(momentParam)
  @ApiResponse({ status: 200, type: CommentPageDto })
  async list(
    @Req() request: AuthenticatedRequest,
    @Param("id", ParseUUIDPipe) momentId: string,
    @Query() query: FeedQueryDto
  ): Promise<CommentPageDto> {
    const page = await this.listComments.execute(
      request.userId,
      momentId,
      query
    );
    return {
      items: page.items.map(toCommentDto),
      nextCursor: page.nextCursor,
    };
  }

  @Patch(":commentId")
  @ApiOperation({ summary: "Edit your own comment" })
  @ApiParam(momentParam)
  @ApiParam(commentParam)
  @ApiBody({ type: UpdateCommentDto })
  @ApiResponse({ status: 200, type: CommentResponseDto })
  @ApiResponse(forbidden)
  async update(
    @Req() request: AuthenticatedRequest,
    @Param("id", ParseUUIDPipe) momentId: string,
    @Param("commentId", ParseUUIDPipe) commentId: string,
    @Body() body: UpdateCommentDto
  ): Promise<CommentResponseDto> {
    const comment = await this.editComment.execute(
      request.userId,
      momentId,
      commentId,
      body.body
    );
    return toCommentDto(comment);
  }

  @Delete(":commentId")
  @HttpCode(204)
  @ApiOperation({ summary: "Delete your own comment (soft delete)" })
  @ApiParam(momentParam)
  @ApiParam(commentParam)
  @ApiResponse({ status: 204, description: "Deleted." })
  @ApiResponse(forbidden)
  async remove(
    @Req() request: AuthenticatedRequest,
    @Param("id", ParseUUIDPipe) momentId: string,
    @Param("commentId", ParseUUIDPipe) commentId: string
  ): Promise<void> {
    await this.deleteComment.execute(request.userId, momentId, commentId);
  }
}
