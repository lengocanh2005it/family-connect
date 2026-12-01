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
import { ErrorResponseDto } from "../../../shared/error-response.dto.js";
import { ClaimFamilyInviteUseCase } from "../application/claim-family-invite.use-case.js";
import { ClaimFamilyInviteDto } from "./dto/family-invite.dto.js";
import { MyFamilyDto } from "./dto/family-response.dto.js";

@ApiTags("families")
@ApiBearerAuth()
@ApiClientVersionHeaders()
@ApiUpgradeRequiredResponse()
@UseGuards(JwtAuthGuard)
@Controller("invites")
export class InvitesController {
  constructor(private readonly claimInvite: ClaimFamilyInviteUseCase) {}

  @Post("claim")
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
  @ApiResponse({
    status: 400,
    description: "VALIDATION_FAILED",
    type: ErrorResponseDto,
  })
  @ApiResponse({
    status: 401,
    description: "UNAUTHORIZED",
    type: ErrorResponseDto,
  })
  @ApiResponse({
    status: 404,
    description: "NOT_FOUND",
    type: ErrorResponseDto,
  })
  @ApiResponse({
    status: 409,
    description:
      "INVITE_ALREADY_USED, ALREADY_FAMILY_MEMBER, or FAMILY_MEMBERSHIP_INACTIVE. A membership conflict leaves an unused invite available.",
    type: ErrorResponseDto,
  })
  @ApiResponse({
    status: 410,
    description: "INVITE_UNAVAILABLE",
    type: ErrorResponseDto,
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
