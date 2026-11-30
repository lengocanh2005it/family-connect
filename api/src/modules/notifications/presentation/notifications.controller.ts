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
  ApiNoContentResponse,
  ApiNotFoundResponse,
  ApiOkResponse,
  ApiOperation,
  ApiParam,
  ApiTags,
  ApiUnauthorizedResponse,
} from "@nestjs/swagger";
import { ErrorResponseDto } from "../../../shared/error-response.dto.js";
import { JwtAuthGuard } from "../../auth/presentation/jwt-auth.guard.js";
import {
  CountUnreadNotificationsUseCase,
  ListNotificationsUseCase,
  MarkAllNotificationsReadUseCase,
  MarkNotificationReadUseCase,
} from "../application/inbox.use-cases.js";
import type { InboxItem } from "../application/notification-inbox.repository.js";
import {
  ListNotificationsQueryDto,
  NotificationDto,
  NotificationPageDto,
  UnreadCountDto,
} from "./notifications.dto.js";

type AuthenticatedRequest = { userId: string };

const toDto = ({
  eventType,
  latestAt,
  readAt,
  createdAt,
  ...item
}: InboxItem): NotificationDto => ({
  ...item,
  type: eventType,
  latestAt: latestAt.toISOString(),
  readAt: readAt?.toISOString() ?? null,
  createdAt: createdAt.toISOString(),
});

@ApiTags("notifications")
@ApiBearerAuth()
@UseGuards(JwtAuthGuard)
@ApiUnauthorizedResponse({
  description: "UNAUTHORIZED: missing or invalid token.",
  type: ErrorResponseDto,
})
@Controller("notifications")
export class NotificationsController {
  constructor(
    private readonly listNotifications: ListNotificationsUseCase,
    private readonly markRead: MarkNotificationReadUseCase,
    private readonly markAllRead: MarkAllNotificationsReadUseCase,
    private readonly countUnread: CountUnreadNotificationsUseCase
  ) {}

  @Get()
  @ApiOperation({
    summary: "List the caller's inbox, newest first",
    description:
      "Only the caller's own notifications, from families they are still an active member of. Notifications whose target was deleted are not listed. A GROUP_MESSAGES row is updated in place (count, latestAt) until it is read, so it can move to the top between pages.",
  })
  @ApiOkResponse({ type: NotificationPageDto })
  @ApiBadRequestResponse({
    description: "VALIDATION_FAILED: bad limit or cursor.",
    type: ErrorResponseDto,
  })
  async list(
    @Req() req: AuthenticatedRequest,
    @Query() query: ListNotificationsQueryDto
  ): Promise<NotificationPageDto> {
    const page = await this.listNotifications.execute(
      req.userId,
      query.limit,
      query.cursor
    );
    return { items: page.items.map(toDto), nextCursor: page.nextCursor };
  }

  @Get("unread-count")
  @ApiOperation({ summary: "Number of unread inbox rows (for the badge)" })
  @ApiOkResponse({ type: UnreadCountDto })
  async unreadCount(@Req() req: AuthenticatedRequest): Promise<UnreadCountDto> {
    return { count: await this.countUnread.execute(req.userId) };
  }

  @Post("read-all")
  @HttpCode(HttpStatus.NO_CONTENT)
  @ApiOperation({ summary: "Mark every notification of the caller read" })
  @ApiNoContentResponse({ description: "Done (also when nothing was unread)." })
  async readAll(@Req() req: AuthenticatedRequest): Promise<void> {
    await this.markAllRead.execute(req.userId);
  }

  @Post(":id/read")
  @HttpCode(HttpStatus.NO_CONTENT)
  @ApiOperation({
    summary: "Mark one notification read",
    description:
      "Idempotent. Reading a GROUP_MESSAGES row closes it: the next group message starts a new row.",
  })
  @ApiParam({ name: "id", format: "uuid" })
  @ApiNoContentResponse({ description: "Read." })
  @ApiBadRequestResponse({
    description: "VALIDATION_FAILED: id is not a UUID.",
    type: ErrorResponseDto,
  })
  @ApiNotFoundResponse({
    description:
      "NOT_FOUND: no such notification for the caller (including another user's).",
    type: ErrorResponseDto,
  })
  async read(
    @Req() req: AuthenticatedRequest,
    @Param("id", new ParseUUIDPipe()) id: string
  ): Promise<void> {
    await this.markRead.execute(req.userId, id);
  }
}
