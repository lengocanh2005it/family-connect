import {
  BadRequestException,
  Body,
  Controller,
  Post,
  Req,
  Res,
  UseGuards,
} from "@nestjs/common";
import {
  ApiBadRequestResponse,
  ApiBearerAuth,
  ApiCreatedResponse,
  ApiGoneResponse,
  ApiHeader,
  ApiOkResponse,
  ApiOperation,
  ApiResponse,
  ApiTags,
  ApiUnauthorizedResponse,
} from "@nestjs/swagger";
import type { FastifyReply } from "fastify";
import { RateLimit } from "../../../presentation/rate-limit/rate-limit.decorator.js";
import { ErrorResponseDto } from "../../../shared/error-response.dto.js";
import { JwtAuthGuard } from "../../auth/presentation/jwt-auth.guard.js";
import { ClaimFamilyInviteUseCase } from "../application/claim-family-invite.use-case.js";
import { ClaimFamilyInviteDto } from "./dto/family-invite.dto.js";
import { MyFamilyDto } from "./dto/family-response.dto.js";

type AuthenticatedRequest = { userId: string; body?: unknown };

@ApiTags("invites")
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
@Controller("invites")
export class InviteController {
  constructor(private readonly claimInvite: ClaimFamilyInviteUseCase) {}

  @Post("claim")
  // Runs after the class-level JwtAuthGuard, so claim-user keys on the caller's Profile.
  @RateLimit("claim-ip", "claim-user")
  @ApiOperation({
    summary: "Join a Family with a Family Invite Token",
    description:
      "Consumes the invite and adds the caller as an active MEMBER in one transaction. If the caller is already an active member of the invite's Family, returns 200 with their current role and leaves the invite unused. Unknown, expired, used and revoked tokens all return the same 410.",
  })
  @ApiCreatedResponse({ type: MyFamilyDto, description: "Joined." })
  @ApiOkResponse({ type: MyFamilyDto, description: "Already a member." })
  @ApiBadRequestResponse({
    type: ErrorResponseDto,
    example: { code: "VALIDATION_FAILED", message: "Validation failed" },
  })
  @ApiGoneResponse({
    type: ErrorResponseDto,
    example: {
      code: "INVITE_UNAVAILABLE",
      message: "Invite is invalid or has expired",
    },
  })
  async claim(
    @Req() request: AuthenticatedRequest,
    @Body() body: ClaimFamilyInviteDto,
    @Res({ passthrough: true }) reply: FastifyReply
  ): Promise<MyFamilyDto> {
    const input = request.body;
    if (!input || typeof input !== "object" || Array.isArray(input)) {
      throw new BadRequestException();
    }
    const { family, joined } = await this.claimInvite.execute(
      request.userId,
      body.token
    );
    reply.status(joined ? 201 : 200);
    return family;
  }
}
