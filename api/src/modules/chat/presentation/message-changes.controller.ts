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
import { SyncMessagesUseCase } from "../application/sync-messages.use-case.js";
import {
  MessageResponseDto,
  toMessageDto,
} from "./dto/message-response.dto.js";

export class MessageChangesPageDto extends SyncPageDto {
  @ApiProperty({
    type: [MessageResponseDto],
    description: "New or changed messages: upsert by `id`.",
  })
  changes!: MessageResponseDto[];
}

@ApiTags("chat")
@ApiBearerAuth()
@UseGuards(JwtAuthGuard)
@Controller()
export class MessageChangesController {
  constructor(private readonly syncMessages: SyncMessagesUseCase) {}

  /* GET /v1/conversations/:id/messages/changes */
  @Get("conversations/:id/messages/changes")
  @ApiOperation({
    summary: "Sync messages changed since a cursor",
    description:
      "Offline catch-up (F21, docs/contracts/sync.md) for the group conversation or a DM, with the same access rule as history. Oldest change first; a LOCATION message carries its snapshot. A deleted message comes back only as a tombstone, without its content. Without `since`: every live message and no tombstones.",
  })
  @ApiParam({ name: "id", description: "Conversation ID", format: "uuid" })
  @ApiOkResponse({ type: MessageChangesPageDto })
  @ApiErrorResponses({
    400: "VALIDATION_FAILED, or SYNC_CURSOR_INVALID: drop the cursor and sync again without `since`.",
    401: "Missing or invalid token.",
    404: "NOT_FOUND. Also returned when the caller is not an active family member, or left this DM (it stays closed after a rejoin): delete the cached conversation and its cursor.",
  })
  async changes(
    @Req() req: { userId: string },
    @Param("id", ParseUUIDPipe) conversationId: string,
    @Query() query: SyncQueryDto
  ): Promise<MessageChangesPageDto> {
    const page = await this.syncMessages.execute(
      req.userId,
      conversationId,
      query
    );
    return toSyncPageDto(page, toMessageDto);
  }
}
