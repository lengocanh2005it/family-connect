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
  ApiNoContentResponse,
  ApiOkResponse,
  ApiOperation,
  ApiParam,
  ApiTags,
} from "@nestjs/swagger";
import { JwtAuthGuard } from "../../auth/presentation/jwt-auth.guard.js";
import {
  ConversationRecord,
  LocationSnapshot,
  MessageContent,
} from "../application/chat.repository.js";
import {
  GetGroupConversationUseCase,
  ListMessagesUseCase,
  MarkConversationReadUseCase,
  SendMessageUseCase,
} from "../application/chat.use-cases.js";
import {
  DirectConversationRecord,
  OpenDirectConversationUseCase,
} from "../application/direct-conversation.use-cases.js";
import { ApiErrorResponses } from "../../../shared/api-error-responses.js";
import {
  ConversationResponseDto,
  DirectConversationResponseDto,
} from "./dto/conversation-response.dto.js";
import { ListMessagesQueryDto } from "./dto/list-messages-query.dto.js";
import {
  MessagePageResponseDto,
  MessageResponseDto,
  toMessageDto,
} from "./dto/message-response.dto.js";
import { OpenDirectConversationDto } from "./dto/open-direct-conversation.dto.js";
import { LocationSnapshotDto } from "./dto/location-snapshot.dto.js";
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

const toSnapshot = (dto: LocationSnapshotDto): LocationSnapshot => ({
  ...dto,
  capturedAt: new Date(dto.capturedAt),
});

/** The validated request as the use case's content; `type` defaults to TEXT. */
const toContent = (dto: SendMessageDto): MessageContent => {
  switch (dto.type) {
    case "PHOTO":
      return { type: "PHOTO", mediaId: dto.mediaId! };
    case "LOCATION":
      return { type: "LOCATION", location: toSnapshot(dto.location!) };
    case "HELP":
      return {
        type: "HELP",
        body: dto.body!,
        location: dto.location ? toSnapshot(dto.location) : null,
      };
    default:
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
    private readonly markRead: MarkConversationReadUseCase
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
      "Get-or-create: one open DIRECT conversation per pair of Family Members, so two members opening it at once get the same conversation. Both must be active members. When either of them leaves or is removed, their conversation is archived and stays closed: after a rejoin this returns a new, empty conversation with a different id.",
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
    const conversation = await this.openDirect.execute(
      req.userId,
      familyId,
      dto.userId
    );
    return toDirectDto(conversation);
  }

  /* POST /v1/conversations/:id/messages */
  @Post("conversations/:id/messages")
  @HttpCode(HttpStatus.CREATED)
  @ApiOperation({
    summary: "Send a message",
    description:
      "Idempotent on (caller, clientMessageId), across all conversations: a retry returns the stored message with 201 and stores nothing new. The sender is the caller from the token. A WebSocket hint tells other members to refetch.",
  })
  @ApiParam({ name: "id", description: "Conversation ID", format: "uuid" })
  @ApiCreatedResponse({
    type: MessageResponseDto,
    description:
      "Message stored, or the one already stored for this clientMessageId.",
  })
  @ApiErrorResponses({
    ...AUTH_AND_VALIDATION,
    404: `${NOT_FOUND} A direct conversation archived by a leave or remove also returns it: open a new one.`,
    409: "CLIENT_MESSAGE_ID_REUSED: the caller already used this clientMessageId in another conversation or for a different message, such as another type, another body or another location snapshot.",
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
      "Newest first, ordered by createdAt then id. Follow nextCursor for older messages.",
  })
  @ApiParam({ name: "id", description: "Conversation ID", format: "uuid" })
  @ApiOkResponse({ type: MessagePageResponseDto })
  @ApiErrorResponses({
    ...AUTH_AND_VALIDATION,
    400: "VALIDATION_FAILED, also for a malformed cursor.",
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

  /* POST /v1/conversations/:id/read */
  @Post("conversations/:id/read")
  @HttpCode(HttpStatus.NO_CONTENT)
  @ApiOperation({
    summary: "Mark a conversation as read (F19)",
    description:
      "Call it when the caller opens the conversation, and when a message arrives while it is open. Marks the caller's own unread inbox notifications about this conversation read: the collapsed GROUP_MESSAGES row and the HELP_REQUESTED rows of a group chat, or the DM_RECEIVED rows of a direct conversation. The next group message then starts a new inbox row. Idempotent, and succeeds when there is nothing to read. No request body.",
  })
  @ApiParam({ name: "id", description: "Conversation ID", format: "uuid" })
  @ApiNoContentResponse({ description: "Marked read." })
  @ApiErrorResponses({
    ...AUTH_AND_VALIDATION,
    404: NOT_FOUND,
  })
  async markConversationRead(
    @Req() req: AuthenticatedRequest,
    @Param("id", ParseUUIDPipe) conversationId: string
  ): Promise<void> {
    await this.markRead.execute(req.userId, conversationId);
  }
}
