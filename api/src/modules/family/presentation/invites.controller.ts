import { Body, Controller, Post, Req, Res, UseGuards } from "@nestjs/common";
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
import { ClaimFamilyInviteDto } from "./dto/family-invite.dto.js";
import { MyFamilyDto } from "./dto/family-response.dto.js";

@ApiTags("families")
@ApiBearerAuth()
@ApiClientVersionHeaders()
@ApiUpgradeRequiredResponse()
@Controller("invites")
export class InvitesController {
  constructor(private readonly claimInvite: ClaimFamilyInviteUseCase) {}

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
    409: "INVITE_ALREADY_USED, ALREADY_FAMILY_MEMBER, or FAMILY_MEMBERSHIP_INACTIVE. A membership conflict leaves an unused invite available.",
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
