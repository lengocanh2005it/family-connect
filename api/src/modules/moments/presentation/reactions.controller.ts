import {
  Body,
  Controller,
  Delete,
  Param,
  ParseUUIDPipe,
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
import { JwtAuthGuard } from "../../auth/presentation/jwt-auth.guard.js";
import {
  RemoveReactionUseCase,
  SetReactionUseCase,
} from "../application/reaction.use-cases.js";
import {
  ReactionSummaryDto,
  SetReactionDto,
  toReactionSummaryDto,
} from "./dto/reaction.dto.js";
import { momentErrors } from "./moments.controller.js";

type AuthenticatedRequest = { userId: string };

const notFound = {
  ...momentErrors[404],
  description:
    "NOT_FOUND – unknown or deleted moment, or the caller is not an active member of the moment's family.",
};
const momentParam = { name: "id", description: "Moment ID", format: "uuid" };

@ApiTags("moments")
@ApiBearerAuth()
@ApiResponse(momentErrors[401])
@ApiResponse(momentErrors[400])
@ApiResponse(notFound)
@UseGuards(JwtAuthGuard)
@Controller("moments/:id/reaction")
export class ReactionsController {
  constructor(
    private readonly setReaction: SetReactionUseCase,
    private readonly removeReaction: RemoveReactionUseCase
  ) {}

  @Put()
  @ApiOperation({
    summary: "Add or change your reaction to a moment",
    description:
      "One reaction per member per moment: a new type replaces the old one. Idempotent: repeating the call changes nothing.",
  })
  @ApiParam(momentParam)
  @ApiBody({ type: SetReactionDto })
  @ApiResponse({
    status: 200,
    type: ReactionSummaryDto,
    description: "The moment's counts after the change.",
  })
  async put(
    @Req() request: AuthenticatedRequest,
    @Param("id", ParseUUIDPipe) momentId: string,
    @Body() body: SetReactionDto
  ): Promise<ReactionSummaryDto> {
    return toReactionSummaryDto(
      await this.setReaction.execute(request.userId, momentId, body.type)
    );
  }

  @Delete()
  @ApiOperation({
    summary: "Remove your reaction from a moment",
    description: "Idempotent: removing when you have no reaction is fine.",
  })
  @ApiParam(momentParam)
  @ApiResponse({
    status: 200,
    type: ReactionSummaryDto,
    description: "The moment's counts after the change.",
  })
  async remove(
    @Req() request: AuthenticatedRequest,
    @Param("id", ParseUUIDPipe) momentId: string
  ): Promise<ReactionSummaryDto> {
    return toReactionSummaryDto(
      await this.removeReaction.execute(request.userId, momentId)
    );
  }
}
