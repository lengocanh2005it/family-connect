import {
  Body,
  Controller,
  Delete,
  HttpCode,
  HttpStatus,
  Param,
  ParseUUIDPipe,
  Put,
  Req,
  UseGuards,
} from "@nestjs/common";
import {
  ApiBearerAuth,
  ApiBody,
  ApiHeader,
  ApiOkResponse,
  ApiOperation,
  ApiParam,
  ApiTags,
} from "@nestjs/swagger";
import { ApiErrorResponses } from "../../../shared/api-error-responses.js";
import { JwtAuthGuard } from "../../auth/presentation/jwt-auth.guard.js";
import { RemoveReactionUseCase } from "../application/remove-reaction.use-case.js";
import { SetReactionUseCase } from "../application/set-reaction.use-case.js";
import type { ReactionSummary } from "../application/moment-reaction.repository.js";
import {
  ReactionStateResponseDto,
  SetReactionDto,
} from "./dto/reaction.dto.js";

function toReactionStateDto(
  summary: ReactionSummary
): ReactionStateResponseDto {
  return { reactionCounts: summary.counts, myReaction: summary.mine };
}

const notFound =
  "NOT_FOUND: the moment does not exist, was deleted, or the caller is not an active member of its family.";

/**
 * Moment reactions (F14, W3-H6). Both routes set a target state (one reaction
 * per member per moment), so a retry is safe without an idempotency key.
 */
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
@UseGuards(JwtAuthGuard)
@Controller()
export class ReactionsController {
  constructor(
    private readonly setReactionUseCase: SetReactionUseCase,
    private readonly removeReactionUseCase: RemoveReactionUseCase
  ) {}

  /* PUT /v1/moments/:id/reaction */
  @Put("moments/:id/reaction")
  @HttpCode(HttpStatus.OK)
  @ApiOperation({
    summary: "Add or change the caller's reaction on a Moment",
    description:
      "One reaction per member per moment: a new type replaces the caller's earlier one, the same type again changes nothing. Returns the counts and the caller's reaction after the change.",
  })
  @ApiParam({ name: "id", description: "Moment ID", format: "uuid" })
  @ApiBody({ type: SetReactionDto })
  @ApiOkResponse({ type: ReactionStateResponseDto })
  @ApiErrorResponses({
    400: "VALIDATION_FAILED: `type` is missing or not a ReactionType.",
    401: "UNAUTHORIZED: missing or invalid token.",
    404: notFound,
    426: "APP_UPDATE_REQUIRED.",
  })
  async setReaction(
    @Param("id", ParseUUIDPipe) momentId: string,
    @Req() req: { userId: string },
    @Body() body: SetReactionDto
  ): Promise<ReactionStateResponseDto> {
    const summary = await this.setReactionUseCase.execute({
      callerId: req.userId,
      momentId,
      type: body.type,
    });
    return toReactionStateDto(summary);
  }

  /* DELETE /v1/moments/:id/reaction */
  @Delete("moments/:id/reaction")
  @HttpCode(HttpStatus.OK)
  @ApiOperation({
    summary: "Remove the caller's reaction from a Moment",
    description:
      "Succeeds also when the caller has no reaction. Returns the counts and the caller's reaction (null) after the change.",
  })
  @ApiParam({ name: "id", description: "Moment ID", format: "uuid" })
  @ApiOkResponse({ type: ReactionStateResponseDto })
  @ApiErrorResponses({
    401: "UNAUTHORIZED: missing or invalid token.",
    404: notFound,
    426: "APP_UPDATE_REQUIRED.",
  })
  async removeReaction(
    @Param("id", ParseUUIDPipe) momentId: string,
    @Req() req: { userId: string }
  ): Promise<ReactionStateResponseDto> {
    const summary = await this.removeReactionUseCase.execute({
      callerId: req.userId,
      momentId,
    });
    return toReactionStateDto(summary);
  }
}
