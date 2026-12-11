import {
  Controller,
  Get,
  HttpCode,
  HttpStatus,
  Param,
  ParseUUIDPipe,
  Post,
  Query,
  Req,
  UseGuards,
} from "@nestjs/common";
import {
  ApiBadRequestResponse,
  ApiBearerAuth,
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
import { SyncQueryDto, toSyncPageDto } from "../../../shared/sync.dto.js";
import { ErrorResponseDto } from "../../../shared/error-response.dto.js";
import { JwtAuthGuard } from "../../auth/presentation/jwt-auth.guard.js";
import { InboxService } from "../application/inbox.service.js";
import { SyncNotificationsUseCase } from "../application/sync-notifications.use-case.js";
import type { InboxRow } from "../application/notification.repository.js";
import {
  DEFAULT_INBOX_LIMIT,
  ListNotificationsQueryDto,
  NotificationChangesPageDto,
  NotificationDto,
  NotificationPageDto,
  UnreadCountDto,
} from "./notifications.dto.js";

type AuthenticatedRequest = { userId: string };

const toDto = (row: InboxRow): NotificationDto => ({
  id: row.id,
  familyId: row.familyId,
  type: row.eventType,
  entityType: row.entityType,
  entityId: row.entityId,
  parentId: row.parentId,
  actorId: row.actorId,
  actorDisplayName: row.actorDisplayName,
  count: row.count,
  latestAt: row.latestAt.toISOString(),
  readAt: row.readAt?.toISOString() ?? null,
  createdAt: row.createdAt.toISOString(),
});

@ApiTags("notifications")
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
@Controller("notifications")
export class NotificationsController {
  constructor(
    private readonly inbox: InboxService,
    private readonly syncNotifications: SyncNotificationsUseCase
  ) {}

  @Get()
  @ApiOperation({
    summary: "List the caller's inbox, newest first (cursor pagination)",
    description:
      "Only the caller's own notifications, from families they are still an active member of. A notification whose target was deleted (comment, moment, message, conversation) is not listed. An unread GROUP_MESSAGES row is updated in place (count, latestAt, actor) and moves to the top, so after a `notification.created` hint refetch the first page.",
  })
  @ApiOkResponse({ type: NotificationPageDto })
  @ApiBadRequestResponse({
    type: ErrorResponseDto,
    description: "VALIDATION_FAILED: bad limit or cursor.",
    example: { code: "VALIDATION_FAILED", message: "Invalid cursor" },
  })
  async list(
    @Req() req: AuthenticatedRequest,
    @Query() query: ListNotificationsQueryDto
  ): Promise<NotificationPageDto> {
    const page = await this.inbox.list(
      req.userId,
      query.limit ?? DEFAULT_INBOX_LIMIT,
      query.cursor
    );
    return { items: page.items.map(toDto), nextCursor: page.nextCursor };
  }

  @Get("changes")
  @ApiOperation({
    summary: "Sync the caller's inbox rows changed since a cursor",
    description:
      "Offline catch-up (F21, docs/contracts/sync.md). Oldest change first. A new row, a read and a collapsed GROUP_MESSAGES count are changes. A row the inbox no longer lists (its target was deleted, or the caller left the family) comes back only as a tombstone, without content; after a rejoin the family's rows come back as changes. Without `since`: every row GET /notifications lists and no tombstones.",
  })
  @ApiOkResponse({ type: NotificationChangesPageDto })
  @ApiBadRequestResponse({
    type: ErrorResponseDto,
    description:
      "VALIDATION_FAILED, or SYNC_CURSOR_INVALID (malformed, or another user's or route's cursor): drop the cursor and sync again without `since`.",
    example: { code: "SYNC_CURSOR_INVALID", message: "Invalid sync cursor" },
  })
  async changes(
    @Req() req: AuthenticatedRequest,
    @Query() query: SyncQueryDto
  ): Promise<NotificationChangesPageDto> {
    return toSyncPageDto(
      await this.syncNotifications.execute(req.userId, query),
      toDto
    );
  }

  @Get("unread-count")
  @ApiOperation({
    summary: "Number of unread inbox rows, for the badge",
    description: "Counts the unread rows GET /notifications lists.",
  })
  @ApiOkResponse({ type: UnreadCountDto })
  async unreadCount(@Req() req: AuthenticatedRequest): Promise<UnreadCountDto> {
    return { count: await this.inbox.unreadCount(req.userId) };
  }

  @Post("read-all")
  @HttpCode(HttpStatus.NO_CONTENT)
  @ApiOperation({
    summary: "Mark every notification of the caller read",
    description:
      "Idempotent. Closes open GROUP_MESSAGES rows: the next group message starts a new row.",
  })
  @ApiNoContentResponse({ description: "Done, also when nothing was unread." })
  async readAll(@Req() req: AuthenticatedRequest): Promise<void> {
    await this.inbox.markAllRead(req.userId);
  }

  @Post(":id/read")
  @HttpCode(HttpStatus.NO_CONTENT)
  @ApiOperation({
    summary: "Mark one notification read",
    description:
      "Idempotent. Reading a GROUP_MESSAGES row closes it: the next group message starts a new row. Opening the chat in the app does the same on the server, so the app need not call this for chat rows.",
  })
  @ApiParam({ name: "id", format: "uuid", description: "Notification ID." })
  @ApiNoContentResponse({ description: "Read." })
  @ApiBadRequestResponse({
    type: ErrorResponseDto,
    description: "VALIDATION_FAILED: id is not a UUID.",
    example: { code: "VALIDATION_FAILED", message: "Validation failed" },
  })
  @ApiNotFoundResponse({
    type: ErrorResponseDto,
    description:
      "NOT_FOUND: no such notification in the caller's inbox, including another user's.",
    example: { code: "NOT_FOUND", message: "Not found" },
  })
  async read(
    @Req() req: AuthenticatedRequest,
    @Param("id", ParseUUIDPipe) id: string
  ): Promise<void> {
    await this.inbox.markRead(req.userId, id);
  }
}
