import {
  Body,
  Controller,
  HttpCode,
  Post,
  Req,
  Res,
  UseGuards,
} from "@nestjs/common";
import {
  ApiBearerAuth,
  ApiBody,
  ApiOperation,
  ApiResponse,
  ApiTags,
} from "@nestjs/swagger";
import type { FastifyReply } from "fastify";
import {
  ApiClientVersionHeaders,
  ApiUpgradeRequiredResponse,
} from "../../auth/presentation/auth.openapi.js";
import { JwtAuthGuard } from "../../auth/presentation/jwt-auth.guard.js";
import { ApiErrorResponses } from "../../../shared/api-error-responses.js";
import { rateLimitGuard } from "../../../shared/rate-limit.guard.js";
import { ApiRateLimit } from "../../../shared/api-rate-limit.js";
import { ClaimFamilyInviteUseCase } from "../application/claim-family-invite.use-case.js";
import { PreviewFamilyInviteUseCase } from "../application/preview-family-invite.use-case.js";
import {
  ClaimFamilyInviteDto,
  FamilyInvitePreviewDto,
} from "./dto/family-invite.dto.js";
import { MyFamilyDto } from "./dto/family-response.dto.js";

@ApiTags("families")
@ApiBearerAuth()
@ApiClientVersionHeaders()
@ApiUpgradeRequiredResponse()
@Controller("invites")
export class InvitesController {
  constructor(
    private readonly claimInvite: ClaimFamilyInviteUseCase,
    private readonly previewInvite: PreviewFamilyInviteUseCase
  ) {}

  @Post("preview")
  @HttpCode(200)
  @UseGuards(
    rateLimitGuard("INVITE_PREVIEW_IP"),
    JwtAuthGuard,
    rateLimitGuard("INVITE_PREVIEW_PROFILE")
  )
  @ApiRateLimit("INVITE_PREVIEW_IP", "INVITE_PREVIEW_PROFILE")
  @ApiOperation({ summary: "Preview a Family Invite without joining" })
  @ApiBody({ type: ClaimFamilyInviteDto })
  @ApiResponse({
    status: 200,
    description: "The Family Invite is still available to claim.",
    type: FamilyInvitePreviewDto,
  })
  @ApiErrorResponses({
    400: "VALIDATION_FAILED",
    401: "UNAUTHORIZED",
    404: "NOT_FOUND",
    409: "INVITE_ALREADY_USED",
    410: "INVITE_UNAVAILABLE",
  })
  async preview(
    @Body() body: ClaimFamilyInviteDto
  ): Promise<FamilyInvitePreviewDto> {
    const result = await this.previewInvite.execute(body.token);
    return { ...result, expiresAt: result.expiresAt.toISOString() };
  }

  @Post("claim")
  @UseGuards(
    rateLimitGuard("INVITE_CLAIM_IP"),
    JwtAuthGuard,
    rateLimitGuard("INVITE_CLAIM_PROFILE")
  )
  @ApiRateLimit("INVITE_CLAIM_IP", "INVITE_CLAIM_PROFILE")
  @ApiOperation({ summary: "Join a Family with a single-use Family Invite" })
  @ApiBody({ type: ClaimFamilyInviteDto })
  @ApiResponse({
    status: 201,
    description: "Joined the Family.",
    type: MyFamilyDto,
  })
  @ApiResponse({
    status: 200,
    description:
      "The original claimant still has an active Family Membership. Returns the current Family and role, including after invite expiry or revocation.",
    type: MyFamilyDto,
  })
  @ApiErrorResponses({
    400: "VALIDATION_FAILED",
    401: "UNAUTHORIZED",
    404: "NOT_FOUND",
    409: "ALREADY_IN_FAMILY, INVITE_ALREADY_USED, or ALREADY_FAMILY_MEMBER. A membership conflict leaves an unused invite available.",
    410: "INVITE_UNAVAILABLE",
  })
  async claim(
    @Req() request: { userId: string },
    @Body() body: ClaimFamilyInviteDto,
    @Res({ passthrough: true }) reply: FastifyReply
  ): Promise<MyFamilyDto> {
    const result = await this.claimInvite.execute(request.userId, body.token);
    reply.status(result.joined ? 201 : 200);
    return result.family;
  }
}
