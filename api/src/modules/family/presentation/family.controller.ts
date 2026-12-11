import {
  BadRequestException,
  Body,
  Controller,
  Delete,
  Get,
  HttpCode,
  Param,
  ParseUUIDPipe,
  Post,
  Put,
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
import { ApiRateLimit } from "../../../shared/api-rate-limit.js";
import { rateLimitGuard } from "../../../shared/rate-limit.guard.js";
import { JwtAuthGuard } from "../../auth/presentation/jwt-auth.guard.js";
import { CreateFamilyInviteUseCase } from "../application/create-family-invite.use-case.js";
import {
  ListFamilyInvitesUseCase,
  RevokeFamilyInviteUseCase,
} from "../application/list-revoke-family-invites.use-case.js";
import {
  DissolveFamilyUseCase,
  LeaveFamilyUseCase,
  RemoveFamilyMemberUseCase,
} from "../application/family-lifecycle.use-cases.js";
import { GetFamilyUseCase } from "../application/get-family.use-case.js";
import {
  CreateFamilyUseCase,
  ListFamilyMembersUseCase,
  ListMyFamiliesUseCase,
} from "../application/family-management.use-cases.js";
import {
  ClearMemberStatusUseCase,
  SetMemberStatusUseCase,
} from "../application/member-status.use-cases.js";
import { CreateFamilyDto } from "./dto/create-family.dto.js";
import {
  DissolveFamilyDto,
  LeaveFamilyDto,
  RemoveFamilyMemberDto,
} from "./dto/family-lifecycle.dto.js";
import {
  CreateFamilyInviteDto,
  FamilyInviteDto,
  FamilyInviteSummaryDto,
} from "./dto/family-invite.dto.js";
import {
  FamilyMemberDto,
  FamilyResponseDto,
  MyFamilyDto,
} from "./dto/family-response.dto.js";
import {
  MemberStatusDto,
  SetMemberStatusDto,
} from "./dto/member-status.dto.js";

type AuthenticatedRequest = { userId: string; body?: unknown };
const badRequest = {
  type: ErrorResponseDto,
  example: { code: "VALIDATION_FAILED", message: "Validation failed" },
};
const notFound = {
  type: ErrorResponseDto,
  example: { code: "NOT_FOUND", message: "Not found" },
};

@ApiTags("families")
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
@Controller("families")
export class FamilyController {
  constructor(
    private readonly getFamily: GetFamilyUseCase,
    private readonly createFamily: CreateFamilyUseCase,
    private readonly listFamilies: ListMyFamiliesUseCase,
    private readonly listMembers: ListFamilyMembersUseCase,
    private readonly createInvite: CreateFamilyInviteUseCase,
    private readonly listInvites: ListFamilyInvitesUseCase,
    private readonly revokeInvite: RevokeFamilyInviteUseCase,
    private readonly leaveFamily: LeaveFamilyUseCase,
    private readonly dissolveFamily: DissolveFamilyUseCase,
    private readonly removeMember: RemoveFamilyMemberUseCase,
    private readonly setMemberStatus: SetMemberStatusUseCase,
    private readonly clearMemberStatus: ClearMemberStatusUseCase
  ) {}

  @Post()
  @ApiOperation({
    summary: "Create a Family and its active Owner membership",
    description:
      "The request ID belongs to the caller's Profile. Retry with the original trimmed name. If the caller lost active membership or the Family was dissolved, the retry returns 404 before the name is compared.",
  })
  @ApiCreatedResponse({ type: FamilyResponseDto })
  @ApiOkResponse({
    type: FamilyResponseDto,
    description: "Existing Family for a matching retry.",
  })
  @ApiBadRequestResponse(badRequest)
  @ApiNotFoundResponse(notFound)
  @ApiConflictResponse({
    type: ErrorResponseDto,
    description:
      "REQUEST_ID_CONFLICT for a changed retry name or ALREADY_IN_FAMILY when the Profile already has an active Family.",
    example: {
      code: "ALREADY_IN_FAMILY",
      message: "Already belongs to a Family",
    },
  })
  async create(
    @Req() request: AuthenticatedRequest,
    @Body() body: CreateFamilyDto,
    @Res({ passthrough: true }) reply: FastifyReply
  ): Promise<FamilyResponseDto> {
    const result = await this.createFamily.execute({
      profileId: request.userId,
      requestId: body.requestId,
      name: body.name,
    });
    reply.status(result.created ? 201 : 200);
    return result.family;
  }

  @Post(":id/invites")
  @UseGuards(rateLimitGuard("INVITE_CREATE_PROFILE"))
  @ApiRateLimit("INVITE_CREATE_PROFILE")
  @ApiOperation({
    summary: "Create a Family Invite as the active Family Owner",
    description:
      "Each successful request creates a separate single-use invite.",
  })
  @ApiParam({ name: "id", description: "Family ID", format: "uuid" })
  @ApiBody({ type: CreateFamilyInviteDto, required: false })
  @ApiCreatedResponse({ type: FamilyInviteDto })
  @ApiBadRequestResponse(badRequest)
  @ApiForbiddenResponse({
    type: ErrorResponseDto,
    example: { code: "FORBIDDEN", message: "Family Owner required" },
  })
  @ApiNotFoundResponse(notFound)
  async invite(
    @Param("id", ParseUUIDPipe) familyId: string,
    @Req() request: AuthenticatedRequest,
    @Body() body: CreateFamilyInviteDto
  ): Promise<FamilyInviteDto> {
    const input = request.body;
    if (
      input !== undefined &&
      (!input || typeof input !== "object" || Array.isArray(input))
    ) {
      throw new BadRequestException();
    }
    const { token, expiresAt } = await this.createInvite.execute(
      request.userId,
      familyId,
      body?.ttl
    );
    return { token, expiresAt: expiresAt.toISOString() };
  }

  @Get(":id/invites")
  @ApiOperation({
    summary: "List outstanding Family Invites as the active Family Owner",
    description:
      "Returns only invites that are unused, unrevoked and unexpired, newest first. RevokedAt is always null in this list.",
  })
  @ApiParam({ name: "id", description: "Family ID", format: "uuid" })
  @ApiOkResponse({ type: [FamilyInviteSummaryDto] })
  @ApiBadRequestResponse(badRequest)
  @ApiForbiddenResponse({
    type: ErrorResponseDto,
    example: { code: "FORBIDDEN", message: "Family Owner required" },
  })
  @ApiNotFoundResponse(notFound)
  async listFamilyInvites(
    @Param("id", ParseUUIDPipe) familyId: string,
    @Req() request: AuthenticatedRequest
  ): Promise<FamilyInviteSummaryDto[]> {
    const invites = await this.listInvites.execute(request.userId, familyId);
    return invites.map((invite) => ({
      id: invite.id,
      createdAt: invite.createdAt.toISOString(),
      expiresAt: invite.expiresAt.toISOString(),
      revokedAt: invite.revokedAt?.toISOString() ?? null,
    }));
  }

  @Post(":id/invites/:inviteId/revoke")
  @HttpCode(200)
  @ApiOperation({
    summary: "Revoke a Family Invite as the active Family Owner",
    description:
      "Idempotent when already revoked: returns the original revokedAt. A used invite returns 409 INVITE_ALREADY_USED.",
  })
  @ApiParam({ name: "id", description: "Family ID", format: "uuid" })
  @ApiParam({
    name: "inviteId",
    description: "Family Invite ID",
    format: "uuid",
  })
  @ApiOkResponse({ type: FamilyInviteSummaryDto })
  @ApiBadRequestResponse(badRequest)
  @ApiForbiddenResponse({
    type: ErrorResponseDto,
    example: { code: "FORBIDDEN", message: "Family Owner required" },
  })
  @ApiNotFoundResponse(notFound)
  @ApiConflictResponse({
    type: ErrorResponseDto,
    example: {
      code: "INVITE_ALREADY_USED",
      message: "Family Invite already used",
    },
  })
  async revokeFamilyInvite(
    @Param("id", ParseUUIDPipe) familyId: string,
    @Param("inviteId", ParseUUIDPipe) inviteId: string,
    @Req() request: AuthenticatedRequest
  ): Promise<FamilyInviteSummaryDto> {
    const invite = await this.revokeInvite.execute(
      request.userId,
      familyId,
      inviteId
    );
    return {
      id: invite.id,
      createdAt: invite.createdAt.toISOString(),
      expiresAt: invite.expiresAt.toISOString(),
      revokedAt: invite.revokedAt.toISOString(),
    };
  }

  @Get()
  @ApiOperation({
    summary: "List the caller's active Family memberships",
    description:
      "Returns zero or one active Family. An empty list is returned when the caller has no active Family.",
  })
  @ApiOkResponse({ type: [MyFamilyDto] })
  list(@Req() request: AuthenticatedRequest) {
    return this.listFamilies.execute(request.userId);
  }

  @Get(":id")
  @ApiOperation({ summary: "Get a family the caller belongs to" })
  @ApiParam({ name: "id", description: "Family ID", format: "uuid" })
  @ApiResponse({ status: 200, type: FamilyResponseDto })
  @ApiBadRequestResponse(badRequest)
  @ApiNotFoundResponse(notFound)
  get(
    @Param("id", ParseUUIDPipe) familyId: string,
    @Req() request: AuthenticatedRequest
  ): Promise<FamilyResponseDto> {
    return this.getFamily.execute(request.userId, familyId);
  }

  @Get(":id/members")
  @ApiOperation({
    summary: "List active members of a Family the caller belongs to",
    description:
      "Owner first, then other active members by join time. userId is the member's Profile ID.",
  })
  @ApiParam({ name: "id", description: "Family ID", format: "uuid" })
  @ApiOkResponse({ type: [FamilyMemberDto] })
  @ApiBadRequestResponse(badRequest)
  @ApiNotFoundResponse(notFound)
  members(
    @Param("id", ParseUUIDPipe) familyId: string,
    @Req() request: AuthenticatedRequest
  ) {
    return this.listMembers.execute(request.userId, familyId);
  }

  @Put(":id/members/me/status")
  @ApiOperation({
    summary: "Set the caller's own quick status",
    description:
      "Replaces the caller's status wholesale. The server computes statusExpiresAt from ttlSeconds. A retry recomputes the expiry. Outsider or inactive membership returns 404.",
  })
  @ApiParam({ name: "id", description: "Family ID", format: "uuid" })
  @ApiBody({ type: SetMemberStatusDto })
  @ApiOkResponse({ type: MemberStatusDto })
  @ApiBadRequestResponse(badRequest)
  @ApiNotFoundResponse(notFound)
  setStatus(
    @Param("id", ParseUUIDPipe) familyId: string,
    @Req() request: AuthenticatedRequest,
    @Body() body: SetMemberStatusDto
  ) {
    return this.setMemberStatus.execute(request.userId, familyId, {
      text: body.text,
      emoji: body.emoji ?? null,
      ttlSeconds: body.ttlSeconds,
    });
  }

  @Delete(":id/members/me/status")
  @HttpCode(204)
  @ApiOperation({
    summary: "Clear the caller's own quick status",
    description:
      "Idempotent for active members: clearing an absent status still returns 204. Outsider or inactive membership returns 404.",
  })
  @ApiParam({ name: "id", description: "Family ID", format: "uuid" })
  @ApiNoContentResponse({ description: "Status cleared (or already absent)." })
  @ApiBadRequestResponse(badRequest)
  @ApiNotFoundResponse(notFound)
  async clearStatus(
    @Param("id", ParseUUIDPipe) familyId: string,
    @Req() request: AuthenticatedRequest
  ): Promise<void> {
    await this.clearMemberStatus.execute(request.userId, familyId);
  }

  @Post(":id/leave")
  @HttpCode(204)
  @ApiOperation({
    summary:
      "Leave a Family, transferring ownership first when called by the Owner",
    description:
      "Actor comes from the JWT. Retry with the same requestId and payload returns 204; a changed payload returns 409 REQUEST_ID_CONFLICT. A Member supplying transferToUserId gets 400 INVALID_OWNER_TRANSFER. An Owner without a valid ACTIVE Member target gets 409 OWNER_MUST_TRANSFER_OR_DISSOLVE.",
  })
  @ApiParam({ name: "id", description: "Family ID", format: "uuid" })
  @ApiBody({ type: LeaveFamilyDto })
  @ApiNoContentResponse({ description: "Membership inactive (or replayed)." })
  @ApiBadRequestResponse(badRequest)
  @ApiForbiddenResponse({
    type: ErrorResponseDto,
    example: { code: "FORBIDDEN", message: "Family Owner required" },
  })
  @ApiNotFoundResponse(notFound)
  @ApiConflictResponse({
    type: ErrorResponseDto,
    description: "REQUEST_ID_CONFLICT or OWNER_MUST_TRANSFER_OR_DISSOLVE.",
    example: {
      code: "REQUEST_ID_CONFLICT",
      message: "Request ID was used with a different payload",
    },
  })
  async leave(
    @Param("id", ParseUUIDPipe) familyId: string,
    @Req() request: AuthenticatedRequest,
    @Body() body: LeaveFamilyDto
  ): Promise<void> {
    await this.leaveFamily.execute({
      profileId: request.userId,
      familyId,
      requestId: body.requestId,
      transferToUserId: body.transferToUserId ?? null,
    });
  }

  @Post(":id/dissolve")
  @HttpCode(204)
  @ApiOperation({
    summary: "Dissolve a Family as its active Owner",
    description:
      "Deletes the Family aggregate. Retry with the same requestId returns 204 even after the Family is gone; a changed payload returns 409 REQUEST_ID_CONFLICT.",
  })
  @ApiParam({ name: "id", description: "Family ID", format: "uuid" })
  @ApiBody({ type: DissolveFamilyDto })
  @ApiNoContentResponse({ description: "Family dissolved (or replayed)." })
  @ApiBadRequestResponse(badRequest)
  @ApiForbiddenResponse({
    type: ErrorResponseDto,
    example: { code: "FORBIDDEN", message: "Family Owner required" },
  })
  @ApiNotFoundResponse(notFound)
  @ApiConflictResponse({
    type: ErrorResponseDto,
    example: {
      code: "REQUEST_ID_CONFLICT",
      message: "Request ID was used with a different payload",
    },
  })
  async dissolve(
    @Param("id", ParseUUIDPipe) familyId: string,
    @Req() request: AuthenticatedRequest,
    @Body() body: DissolveFamilyDto
  ): Promise<void> {
    await this.dissolveFamily.execute({
      profileId: request.userId,
      familyId,
      requestId: body.requestId,
    });
  }

  @Delete(":id/members/:userId")
  @HttpCode(204)
  @ApiOperation({
    summary: "Remove another active Member as the Family Owner",
    description:
      "Only the active Owner may remove a different ACTIVE Member. Retry with the same requestId and target returns 204; a changed payload returns 409 REQUEST_ID_CONFLICT. Removing the Owner or the caller is rejected; an inactive or unknown target returns the protected 404.",
  })
  @ApiParam({ name: "id", description: "Family ID", format: "uuid" })
  @ApiParam({
    name: "userId",
    description: "Target member Profile ID",
    format: "uuid",
  })
  @ApiBody({ type: RemoveFamilyMemberDto })
  @ApiNoContentResponse({ description: "Member removed." })
  @ApiBadRequestResponse(badRequest)
  @ApiForbiddenResponse({
    type: ErrorResponseDto,
    example: { code: "FORBIDDEN", message: "Family Owner required" },
  })
  @ApiNotFoundResponse(notFound)
  @ApiConflictResponse({
    type: ErrorResponseDto,
    example: {
      code: "REQUEST_ID_CONFLICT",
      message: "Request ID was used with a different payload",
    },
  })
  async remove(
    @Param("id", ParseUUIDPipe) familyId: string,
    @Param("userId", ParseUUIDPipe) userId: string,
    @Req() request: AuthenticatedRequest,
    @Body() body: RemoveFamilyMemberDto
  ): Promise<void> {
    await this.removeMember.execute({
      profileId: request.userId,
      familyId,
      targetUserId: userId,
      requestId: body.requestId,
    });
  }
}
