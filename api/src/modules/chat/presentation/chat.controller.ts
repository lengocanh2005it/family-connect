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
  MessageRecord,
} from "../application/chat.repository.js";
import {
  GetGroupConversationUseCase,
  ListMessagesUseCase,
  SendMessageUseCase,
} from "../application/chat.use-cases.js";
import { ApiErrorResponses } from "./api-error-responses.js";
import { ConversationResponseDto } from "./dto/conversation-response.dto.js";
import { ListMessagesQueryDto } from "./dto/list-messages-query.dto.js";
import {
  MessagePageResponseDto,
  MessageResponseDto,
} from "./dto/message-response.dto.js";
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

const toMessageDto = (message: MessageRecord): MessageResponseDto => ({
  id: message.id,
  conversationId: message.conversationId,
  senderId: message.senderId,
  clientMessageId: message.clientMessageId,
  type: message.type,
  body: message.body,
  createdAt: message.createdAt.toISOString(),
});

@ApiTags("chat")
@ApiBearerAuth()
@UseGuards(JwtAuthGuard)
@Controller()
export class ChatController {
  constructor(
    private readonly getGroup: GetGroupConversationUseCase,
    private readonly sendMessages: SendMessageUseCase,
    private readonly listMessagesUseCase: ListMessagesUseCase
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

  /* POST /v1/conversations/:id/messages */
  @Post("conversations/:id/messages")
  @HttpCode(HttpStatus.CREATED)
  @ApiOperation({
    summary: "Send a text message",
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
    404: NOT_FOUND,
    409: "CLIENT_MESSAGE_ID_REUSED: the caller already used this clientMessageId in another conversation or with a different body.",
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
      body: dto.body,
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
    400: "VALIDATION_FAILED, also for a cursor the server did not issue.",
    404: NOT_FOUND,
    501: "NOT_IMPLEMENTED until paged history lands (W1-B5 part 2).",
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
}
