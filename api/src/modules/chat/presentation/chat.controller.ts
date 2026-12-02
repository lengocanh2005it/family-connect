import {
  Body,
  Controller,
  Get,
  HttpCode,
  HttpStatus,
  NotImplementedException,
  Param,
  ParseUUIDPipe,
  Post,
  Query,
} from "@nestjs/common";
import {
  ApiBearerAuth,
  ApiCreatedResponse,
  ApiOkResponse,
  ApiOperation,
  ApiParam,
  ApiTags,
} from "@nestjs/swagger";
import { ApiErrorResponses } from "../../../shared/api-error-responses.js";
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
const HIDDEN_FROM_OUTSIDERS =
  "Also returned when the caller is not an active member.";
const CONVERSATION_NOT_FOUND = `CONVERSATION_NOT_FOUND. ${HIDDEN_FROM_OUTSIDERS}`;

@ApiTags("chat")
@ApiBearerAuth()
@Controller()
export class ChatController {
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
    404: `FAMILY_NOT_FOUND. ${HIDDEN_FROM_OUTSIDERS}`,
  })
  getGroupConversation(
    @Param("id", ParseUUIDPipe) _familyId: string
  ): ConversationResponseDto {
    throw new NotImplementedException();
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
    404: CONVERSATION_NOT_FOUND,
    409: "CLIENT_MESSAGE_ID_REUSED: the caller already used this clientMessageId in another conversation or with a different body.",
  })
  sendMessage(
    @Param("id", ParseUUIDPipe) _conversationId: string,
    @Body() _dto: SendMessageDto
  ): MessageResponseDto {
    throw new NotImplementedException();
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
    400: "VALIDATION_FAILED / INVALID_CURSOR.",
    404: CONVERSATION_NOT_FOUND,
  })
  listMessages(
    @Param("id", ParseUUIDPipe) _conversationId: string,
    @Query() _query: ListMessagesQueryDto
  ): MessagePageResponseDto {
    throw new NotImplementedException();
  }
}
