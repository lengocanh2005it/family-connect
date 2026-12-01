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
import { SyncQueryDto, toSyncPageDto } from "../../../shared/sync.dto.js";
import { JwtAuthGuard } from "../../auth/presentation/jwt-auth.guard.js";
import { CreateFamilyInviteUseCase } from "../application/create-family-invite.use-case.js";
import { GetFamilyUseCase } from "../application/get-family.use-case.js";
import { RevokeFamilyInviteUseCase } from "../application/revoke-family-invite.use-case.js";
import {
  CreateFamilyUseCase,
  ListFamilyMembersUseCase,
  ListMyFamiliesUseCase,
} from "../application/family-management.use-cases.js";
import {
  LeaveFamilyUseCase,
  RemoveMemberUseCase,
  TransferOwnershipUseCase,
} from "../application/membership.use-cases.js";
import { SyncFamilyMembersUseCase } from "../application/sync-members.use-case.js";
import { CreateFamilyDto } from "./dto/create-family.dto.js";
import {
  CreateFamilyInviteDto,
  FamilyInviteDto,
} from "./dto/family-invite.dto.js";
import {
  FamilyMemberChangesDto,
  FamilyMemberDto,
  FamilyResponseDto,
  MyFamilyDto,
} from "./dto/family-response.dto.js";
import { TransferOwnershipDto } from "./dto/transfer-ownership.dto.js";

type AuthenticatedRequest = { userId: string; body?: unknown };
const badRequest = {
  type: ErrorResponseDto,
  example: { code: "VALIDATION_FAILED", message: "Validation failed" },
};
const notFound = {
  type: ErrorResponseDto,
  example: { code: "NOT_FOUND", message: "Not found" },
};
const ownerRequired = {
  type: ErrorResponseDto,
  example: { code: "FORBIDDEN", message: "Family Owner required" },
};
const revocation =
  "In the same transaction the member's active location shares in this Family stop, they stop being a share recipient and they leave its conversations; their sockets then leave the Family's rooms.";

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
    private readonly syncMembers: SyncFamilyMembersUseCase,
    private readonly revokeInvite: RevokeFamilyInviteUseCase,
    private readonly leaveFamily: LeaveFamilyUseCase,
    private readonly transferOwnership: TransferOwnershipUseCase,
    private readonly removeMember: RemoveMemberUseCase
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
    example: {
      code: "REQUEST_ID_CONFLICT",
      message: "Request ID was used with a different name",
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
  @ApiOperation({
    summary: "Create a Family Invite as the active Family Owner",
    description:
      "Each successful request creates a separate single-use invite.",
  })
  @ApiParam({ name: "id", description: "Family ID", format: "uuid" })
  @ApiBody({ type: CreateFamilyInviteDto, required: false })
  @ApiCreatedResponse({ type: FamilyInviteDto })
  @ApiBadRequestResponse(badRequest)
  @ApiForbiddenResponse(ownerRequired)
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
    const { id, token, expiresAt } = await this.createInvite.execute(
      request.userId,
      familyId,
      body?.ttl
    );
    return { id, token, expiresAt: expiresAt.toISOString() };
  }

  @Delete(":id/invites/:inviteId")
  @HttpCode(204)
  @ApiOperation({
    summary: "Revoke a Family Invite as the active Family Owner",
    description:
      "The invite can no longer be claimed. Revoking an invite that is already used, expired or revoked also returns 204.",
  })
  @ApiParam({ name: "id", description: "Family ID", format: "uuid" })
  @ApiParam({
    name: "inviteId",
    description: "Family Invite ID",
    format: "uuid",
  })
  @ApiNoContentResponse({ description: "Revoked." })
  @ApiBadRequestResponse(badRequest)
  @ApiForbiddenResponse({
    type: ErrorResponseDto,
    example: { code: "FORBIDDEN", message: "Family Owner required" },
  })
  @ApiNotFoundResponse(notFound)
  async revoke(
    @Param("id", ParseUUIDPipe) familyId: string,
    @Param("inviteId", ParseUUIDPipe) inviteId: string,
    @Req() request: AuthenticatedRequest
  ): Promise<void> {
    await this.revokeInvite.execute(request.userId, familyId, inviteId);
  }

  @Post(":id/leave")
  @HttpCode(204)
  @ApiOperation({
    summary: "Leave a Family",
    description: `Any Member can leave. The Owner must transfer ownership first (409 OWNER_TRANSFER_REQUIRED) unless they are the last active member: then leaving dissolves the Family. ${revocation}`,
  })
  @ApiParam({ name: "id", description: "Family ID", format: "uuid" })
  @ApiNoContentResponse({ description: "The caller is no longer a member." })
  @ApiBadRequestResponse(badRequest)
  @ApiNotFoundResponse(notFound)
  @ApiConflictResponse({
    type: ErrorResponseDto,
    example: {
      code: "OWNER_TRANSFER_REQUIRED",
      message: "Transfer ownership before leaving the family",
    },
  })
  async leave(
    @Param("id", ParseUUIDPipe) familyId: string,
    @Req() request: AuthenticatedRequest
  ): Promise<void> {
    await this.leaveFamily.execute(request.userId, familyId);
  }

  @Post(":id/transfer-ownership")
  @HttpCode(204)
  @ApiOperation({
    summary: "Make another active member the Owner",
    description:
      "Owner only. The caller becomes a MEMBER and the target the OWNER in one transaction, so the Family always has exactly one Owner. Transferring to yourself is 400; a target who is not an active member is 404.",
  })
  @ApiParam({ name: "id", description: "Family ID", format: "uuid" })
  @ApiNoContentResponse({ description: "Ownership transferred." })
  @ApiBadRequestResponse(badRequest)
  @ApiForbiddenResponse(ownerRequired)
  @ApiNotFoundResponse(notFound)
  async transfer(
    @Param("id", ParseUUIDPipe) familyId: string,
    @Req() request: AuthenticatedRequest,
    @Body() body: TransferOwnershipDto
  ): Promise<void> {
    await this.transferOwnership.execute(request.userId, familyId, body.userId);
  }

  @Delete(":id/members/:userId")
  @HttpCode(204)
  @ApiOperation({
    summary: "Remove a member from the Family",
    description: `Owner only. Removing yourself is 400 (leave instead); a target who is not an active member is 404. ${revocation}`,
  })
  @ApiParam({ name: "id", description: "Family ID", format: "uuid" })
  @ApiParam({
    name: "userId",
    description: "Profile ID of the member",
    format: "uuid",
  })
  @ApiNoContentResponse({ description: "The member was removed." })
  @ApiBadRequestResponse(badRequest)
  @ApiForbiddenResponse(ownerRequired)
  @ApiNotFoundResponse(notFound)
  async remove(
    @Param("id", ParseUUIDPipe) familyId: string,
    @Param("userId", ParseUUIDPipe) memberId: string,
    @Req() request: AuthenticatedRequest
  ): Promise<void> {
    await this.removeMember.execute(request.userId, familyId, memberId);
  }

  @Get()
  @ApiOperation({
    summary: "List the caller's active Family memberships",
    description:
      "Newest joined first. An empty list is returned when the caller has no active memberships.",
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

  @Get(":id/members/changes")
  @ApiOperation({
    summary: "Member changes since a cursor (offline sync)",
    description:
      "Changed members and tombstones (left or removed) after `since`, oldest change first. Without `since`, a snapshot of active members. Repeat with `nextCursor` while `hasMore` is true. See docs/contracts/sync.md.",
  })
  @ApiParam({ name: "id", description: "Family ID", format: "uuid" })
  @ApiOkResponse({ type: FamilyMemberChangesDto })
  @ApiBadRequestResponse({
    type: ErrorResponseDto,
    description:
      "VALIDATION_FAILED, or SYNC_CURSOR_INVALID for a cursor this route did not issue: drop it and sync without `since`.",
  })
  @ApiNotFoundResponse({
    ...notFound,
    description:
      "NOT_FOUND. Also when the caller is not, or is no longer, an active member: clear the family's cache.",
  })
  async memberChanges(
    @Param("id", ParseUUIDPipe) familyId: string,
    @Query() query: SyncQueryDto,
    @Req() request: AuthenticatedRequest
  ): Promise<FamilyMemberChangesDto> {
    const page = await this.syncMembers.execute(
      request.userId,
      familyId,
      query
    );
    return toSyncPageDto(page, ({ id, displayName, role }) => ({
      userId: id,
      displayName,
      role,
    }));
  }
}
