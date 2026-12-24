import {
  Controller,
  Get,
  Param,
  ParseUUIDPipe,
  Query,
  Req,
  UseGuards,
} from "@nestjs/common";
import {
  ApiBearerAuth,
  ApiOkResponse,
  ApiOperation,
  ApiParam,
  ApiProperty,
  ApiTags,
} from "@nestjs/swagger";
import { ApiErrorResponses } from "../../../shared/api-error-responses.js";
import {
  SyncPageDto,
  SyncQueryDto,
  toSyncPageDto,
} from "../../../shared/sync.dto.js";
import { JwtAuthGuard } from "../../auth/presentation/jwt-auth.guard.js";
import { SyncMembersUseCase } from "../application/sync-members.use-case.js";
import { FamilyMemberDto } from "./dto/family-response.dto.js";

export class MemberChangesPageDto extends SyncPageDto {
  @ApiProperty({
    type: [FamilyMemberDto],
    description:
      "New or changed active members: upsert by `userId`. Tombstone `id`s are `userId`s too.",
  })
  changes!: FamilyMemberDto[];
}

@ApiTags("families")
@ApiBearerAuth()
@UseGuards(JwtAuthGuard)
@Controller("families")
export class MemberChangesController {
  constructor(private readonly syncMembers: SyncMembersUseCase) {}

  /* GET /v1/families/:id/members/changes */
  @Get(":id/members/changes")
  @ApiOperation({
    summary: "Sync family members changed since a cursor",
    description:
      "Offline catch-up (F21, docs/contracts/sync.md). Oldest change first. A member who left or was removed comes back only as a tombstone, without a name. A rename or a new profile picture is a change. Without `since`: every active member and no tombstones.",
  })
  @ApiParam({ name: "id", description: "Family ID", format: "uuid" })
  @ApiOkResponse({ type: MemberChangesPageDto })
  @ApiErrorResponses({
    400: "VALIDATION_FAILED, or SYNC_CURSOR_INVALID: drop the cursor and sync again without `since`.",
    401: "Missing or invalid token.",
    404: "NOT_FOUND. Also returned when the caller is not an active member: delete the cached family data and its cursors.",
  })
  async changes(
    @Req() req: { userId: string },
    @Param("id", ParseUUIDPipe) familyId: string,
    @Query() query: SyncQueryDto
  ): Promise<MemberChangesPageDto> {
    const page = await this.syncMembers.execute(req.userId, familyId, query);
    return toSyncPageDto(page, ({ id, displayName, avatarVersion, role }) => ({
      userId: id,
      displayName,
      avatarVersion,
      role,
    }));
  }
}
