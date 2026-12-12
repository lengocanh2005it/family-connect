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
import { SyncMomentsUseCase } from "../application/sync-moments.use-case.js";
import { MomentResponseDto } from "./dto/moment-response.dto.js";
import { toMomentDto } from "./moments.controller.js";

export class MomentChangesPageDto extends SyncPageDto {
  @ApiProperty({
    type: [MomentResponseDto],
    description: "New or changed moments: upsert by `id`.",
  })
  changes!: MomentResponseDto[];
}

@ApiTags("moments")
@ApiBearerAuth()
@UseGuards(JwtAuthGuard)
@Controller()
export class MomentChangesController {
  constructor(private readonly syncMoments: SyncMomentsUseCase) {}

  /* GET /v1/families/:id/moments/changes */
  @Get("families/:id/moments/changes")
  @ApiOperation({
    summary: "Sync family moments changed since a cursor",
    description:
      "Offline catch-up (F21, docs/contracts/sync.md). Oldest change first. An edit, a changed comment count and a changed reaction are changes; `myReaction` is the caller's own. A deleted moment comes back only as a tombstone, without its content. Without `since`: every live moment and no tombstones.",
  })
  @ApiParam({ name: "id", description: "Family ID", format: "uuid" })
  @ApiOkResponse({ type: MomentChangesPageDto })
  @ApiErrorResponses({
    400: "VALIDATION_FAILED, or SYNC_CURSOR_INVALID: drop the cursor and sync again without `since`.",
    401: "Missing or invalid token.",
    404: "NOT_FOUND. Also returned when the caller is not an active member: delete the cached family data and its cursors.",
  })
  async changes(
    @Req() req: { userId: string },
    @Param("id", ParseUUIDPipe) familyId: string,
    @Query() query: SyncQueryDto
  ): Promise<MomentChangesPageDto> {
    const page = await this.syncMoments.execute(req.userId, familyId, query);
    return toSyncPageDto(page, toMomentDto);
  }
}
