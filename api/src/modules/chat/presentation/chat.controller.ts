import {
  Body,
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
  ApiBearerAuth,
  ApiCreatedResponse,
  ApiOkResponse,
  ApiOperation,
  ApiParam,
  ApiTags,
} from "@nestjs/swagger";
import { JwtAuthGuard } from "../../auth/presentation/jwt-auth.guard.js";
import {
  ConversationRecord,
  DirectConversationRecord,
  MessageRecord,
} from "../application/chat.repository.js";
import {
  GetGroupConversationUseCase,
  ListMessagesUseCase,
  SendMessageUseCase,
  type SendMessageCommand,
} from "../application/chat.use-cases.js";
import {
  ListDirectConversationsUseCase,
  OpenDirectConversationUseCase,
} from "../application/direct-conversation.use-cases.js";
import { SyncMessagesUseCase } from "../application/sync-messages.use-case.js";
import { SyncQueryDto, toSyncPageDto } from "../../../shared/sync.dto.js";
import { ApiErrorResponses } from "./api-error-responses.js";
import {
  ConversationResponseDto,
  DirectConversationResponseDto,
} from "./dto/conversation-response.dto.js";
import { ListMessagesQueryDto } from "./dto/list-messages-query.dto.js";
import {
  MessageChangesResponseDto,
  MessagePageResponseDto,
  MessageResponseDto,
} from "./dto/message-response.dto.js";
import { OpenDirectConversationDto } from "./dto/open-direct-conversation.dto.js";
import { SendMessageDto } from "./dto/send-message.dto.js";

const AUTH_AND_VALIDATION = {
  400: "VALIDATION_FAILED.",
  401: "Missing or invalid token.",
};
// One body for "missing" and "not yours", so outsiders learn nothing.
const NOT_FOUND =
  "NOT_FOUND. Also returned when the caller is not an active member.";

type AuthenticatedRequest = { userId: string };

const toConversationDto = (
  conversation: ConversationRecord
): ConversationResponseDto => ({
  id: conversation.id,
  familyId: conversation.familyId,
  type: conversation.type,
  createdAt: conversation.createdAt.toISOString(),
});

const toDirectDto = (
  conversation: DirectConversationRecord
): DirectConversationResponseDto => ({
  ...toConversationDto(conversation),
  peerUserId: conversation.peerUserId,
});

const toMessageDto = (message: MessageRecord): MessageResponseDto => ({
  id: message.id,
  conversationId: message.conversationId,
  senderId: message.senderId,
  clientMessageId: message.clientMessageId,
  type: message.type,
  body: message.body,
  location: message.location && {
    lat: message.location.lat,
    lon: message.location.lon,
    accuracy: message.location.accuracy,
    capturedAt: message.location.capturedAt.toISOString(),
  },
  mediaId: message.mediaId,
  createdAt: message.createdAt.toISOString(),
});

/** The payload the type asks for; the DTO already checked it is present. */
const toContent = (dto: SendMessageDto): SendMessageCommand["content"] => {
  switch (dto.type ?? "TEXT") {
    case "LOCATION": {
      const { lat, lon, accuracy, capturedAt } = dto.location!;
      return {
        type: "LOCATION",
        location: { lat, lon, accuracy, capturedAt: new Date(capturedAt) },
      };
    }
    case "PHOTO":
      return { type: "PHOTO", mediaId: dto.mediaId! };
    case "TEXT":
      return { type: "TEXT", body: dto.body! };
  }
};

@ApiTags("chat")
@ApiBearerAuth()
@UseGuards(JwtAuthGuard)
@Controller()
export class ChatController {
  constructor(
    private readonly getGroup: GetGroupConversationUseCase,
    private readonly sendMessages: SendMessageUseCase,
    private readonly listMessagesUseCase: ListMessagesUseCase,
    private readonly openDirect: OpenDirectConversationUseCase,
    private readonly listDirect: ListDirectConversationsUseCase,
    private readonly syncMessages: SyncMessagesUseCase
  ) {}

  /* GET /v1/families/:id/conversations/group */
  @Get("families/:id/conversations/group")
  @ApiOperation({
    summary: "Get the family group conversation",
    description:
      "Created on first access and unique per family, so concurrent first calls return the same conversation.",
  })
  @ApiParam({ name: "id", description: "Family ID", format: "uuid" })
  @ApiOkResponse({ type: ConversationResponseDto })
  @ApiErrorResponses({
    ...AUTH_AND_VALIDATION,
    404: NOT_FOUND,
  })
  async getGroupConversation(
    @Req() req: AuthenticatedRequest,
    @Param("id", ParseUUIDPipe) familyId: string
  ): Promise<ConversationResponseDto> {
    return toConversationDto(await this.getGroup.execute(req.userId, familyId));
  }

  /* POST /v1/families/:id/conversations/direct */
  @Post("families/:id/conversations/direct")
  @HttpCode(HttpStatus.OK)
  @ApiOperation({
    summary: "Open a direct conversation with another member (F17)",
    description:
      "Get-or-create: one DIRECT conversation per pair of users in a family, so two members opening it at once get the same conversation. Both must be active members.",
  })
  @ApiParam({ name: "id", description: "Family ID", format: "uuid" })
  @ApiOkResponse({ type: DirectConversationResponseDto })
  @ApiErrorResponses({
    ...AUTH_AND_VALIDATION,
    400: "VALIDATION_FAILED, also when userId is the caller.",
    404: "NOT_FOUND. Also returned when the caller or the other user is not an active member.",
  })
  async openDirectConversation(
    @Req() req: AuthenticatedRequest,
    @Param("id", ParseUUIDPipe) familyId: string,
    @Body() dto: OpenDirectConversationDto
  ): Promise<DirectConversationResponseDto> {
    return toDirectDto(
      await this.openDirect.execute(req.userId, familyId, dto.userId)
    );
  }

  /* GET /v1/families/:id/conversations/direct */
  @Get("families/:id/conversations/direct")
  @ApiOperation({
    summary: "List the caller's direct conversations in a family",
    description: "Conversations the caller has not left, newest first.",
  })
  @ApiParam({ name: "id", description: "Family ID", format: "uuid" })
  @ApiOkResponse({ type: [DirectConversationResponseDto] })
  @ApiErrorResponses({ ...AUTH_AND_VALIDATION, 404: NOT_FOUND })
  async listDirectConversations(
    @Req() req: AuthenticatedRequest,
    @Param("id", ParseUUIDPipe) familyId: string
  ): Promise<DirectConversationResponseDto[]> {
    const list = await this.listDirect.execute(req.userId, familyId);
    return list.map(toDirectDto);
  }

  /* POST /v1/conversations/:id/messages */
  @Post("conversations/:id/messages")
  @HttpCode(HttpStatus.CREATED)
  @ApiOperation({
    summary: "Send a text, location or photo message (F16, F18)",
    description:
      "`type` picks the payload: TEXT (the default) needs `body`, LOCATION needs `location`, PHOTO needs `mediaId`. A location is a one-off snapshot: it is stored as sent and never updated, and it never starts live tracking. PHOTO needs a `mediaId` the caller uploaded to this conversation's family with POST /v1/families/{id}/media; any other media id gets 404. Readers download it with GET /v1/media/{mediaId}. Idempotent on (caller, clientMessageId), across all conversations: a retry returns the stored message with 201 and stores nothing new. The sender is the caller from the token. A new message (not a retry) sends the `message.created` hint to every socket in the conversation, the sender's included, and `notification.created` to each member whose inbox changed: one collapsed GROUP_MESSAGES row per member for the group chat, DM_RECEIVED for the other participant of a direct conversation.",
  })
  @ApiParam({ name: "id", description: "Conversation ID", format: "uuid" })
  @ApiCreatedResponse({
    type: MessageResponseDto,
    description:
      "Message stored, or the one already stored for this clientMessageId.",
  })
  @ApiErrorResponses({
    ...AUTH_AND_VALIDATION,
    400: "VALIDATION_FAILED, also for coordinates out of range and a capturedAt more than 5 minutes ahead of the server clock.",
    404: `${NOT_FOUND} Also for a PHOTO whose mediaId the caller did not upload to this family.`,
    409: "CLIENT_MESSAGE_ID_REUSED: the caller already used this clientMessageId in another conversation or with a different type or payload. A stored snapshot is never changed.",
  })
  async sendMessage(
    @Req() req: AuthenticatedRequest,
    @Param("id", ParseUUIDPipe) conversationId: string,
    @Body() dto: SendMessageDto
  ): Promise<MessageResponseDto> {
    const message = await this.sendMessages.execute({
      callerId: req.userId,
      conversationId,
      clientMessageId: dto.clientMessageId,
      content: toContent(dto),
    });
    return toMessageDto(message);
  }

  /* GET /v1/conversations/:id/messages */
  @Get("conversations/:id/messages")
  @ApiOperation({
    summary: "List message history",
    description:
      "Newest first, ordered by createdAt then id. Follow nextCursor for older messages. Reading the first page (no cursor) opens the conversation: the caller's inbox rows for it become read, and the next group message starts a new row.",
  })
  @ApiParam({ name: "id", description: "Conversation ID", format: "uuid" })
  @ApiOkResponse({ type: MessagePageResponseDto })
  @ApiErrorResponses({
    ...AUTH_AND_VALIDATION,
    400: "VALIDATION_FAILED, also for a cursor the server did not issue.",
    404: NOT_FOUND,
  })
  async listMessages(
    @Req() req: AuthenticatedRequest,
    @Param("id", ParseUUIDPipe) conversationId: string,
    @Query() query: ListMessagesQueryDto
  ): Promise<MessagePageResponseDto> {
    const page = await this.listMessagesUseCase.execute(
      req.userId,
      conversationId,
      query
    );
    return {
      items: page.items.map(toMessageDto),
      nextCursor: page.nextCursor,
    };
  }

  /* GET /v1/conversations/:id/messages/changes */
  @Get("conversations/:id/messages/changes")
  @ApiOperation({
    summary: "Message changes since a cursor (offline sync)",
    description:
      "Messages sent or changed and tombstones (deleted) after `since`, oldest change first. Without `since`, a snapshot of the whole conversation. Repeat with `nextCursor` while `hasMore` is true. See docs/contracts/sync.md.",
  })
  @ApiParam({ name: "id", description: "Conversation ID", format: "uuid" })
  @ApiOkResponse({ type: MessageChangesResponseDto })
  @ApiErrorResponses({
    ...AUTH_AND_VALIDATION,
    400: "VALIDATION_FAILED, or SYNC_CURSOR_INVALID for a cursor this route did not issue or one issued more than 30 days ago: drop it and sync without `since`.",
    404: `${NOT_FOUND} Clear the conversation's cache.`,
  })
  async messageChanges(
    @Req() req: AuthenticatedRequest,
    @Param("id", ParseUUIDPipe) conversationId: string,
    @Query() query: SyncQueryDto
  ): Promise<MessageChangesResponseDto> {
    const page = await this.syncMessages.execute(
      req.userId,
      conversationId,
      query
    );
    return toSyncPageDto(page, toMessageDto);
  }
}
