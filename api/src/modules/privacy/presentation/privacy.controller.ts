import {
  Body,
  Controller,
  Get,
  Post,
  Req,
  Res,
  UseGuards,
} from "@nestjs/common";
import {
  ApiBadRequestResponse,
  ApiBearerAuth,
  ApiCreatedResponse,
  ApiOkResponse,
  ApiOperation,
  ApiTags,
  ApiUnauthorizedResponse,
} from "@nestjs/swagger";
import type { FastifyReply } from "fastify";
import { ErrorResponseDto } from "../../../shared/error-response.dto.js";
import { JwtAuthGuard } from "../../auth/presentation/jwt-auth.guard.js";
import {
  ApiClientVersionHeaders,
  ApiUpgradeRequiredResponse,
} from "../../auth/presentation/auth.openapi.js";
import {
  GetMyPrivacyUseCase,
  RequestDataDeletionUseCase,
} from "../application/privacy.use-cases.js";
import {
  CreateDeletionRequestDto,
  DeletionRequestDto,
  MyPrivacyDto,
} from "./dto/privacy.dto.js";

type AuthenticatedRequest = { userId: string };

/** F22 / W3-N1: what the caller shares and with whom, and data deletion requests. */
@ApiTags("privacy")
@ApiBearerAuth()
@ApiClientVersionHeaders()
@ApiUnauthorizedResponse({
  type: ErrorResponseDto,
  example: { code: "UNAUTHORIZED", message: "Unauthorized" },
})
@ApiUpgradeRequiredResponse()
@UseGuards(JwtAuthGuard)
@Controller("me")
export class PrivacyController {
  constructor(
    private readonly getPrivacy: GetMyPrivacyUseCase,
    private readonly requestDeletion: RequestDataDeletionUseCase
  ) {}

  @Get("privacy")
  @ApiOperation({
    summary: "List my active shares and who can see my location",
    description:
      "Only the caller's own shares. Stop one with POST /v1/shares/{id}/stop.",
  })
  @ApiOkResponse({ type: MyPrivacyDto })
  async privacy(@Req() request: AuthenticatedRequest): Promise<MyPrivacyDto> {
    const { shares } = await this.getPrivacy.execute(request.userId);
    return {
      shares: shares.map((share) => ({
        ...share,
        startedAt: share.startedAt.toISOString(),
        expiresAt: share.expiresAt.toISOString(),
        viewers: [...share.viewers],
      })),
    };
  }

  @Post("deletion-requests")
  @ApiOperation({
    summary: "Request deletion of my data",
    description:
      "Only stores the request; the team processes it by hand. While one is PENDING, another call returns it with 200.",
  })
  @ApiCreatedResponse({ type: DeletionRequestDto })
  @ApiOkResponse({
    type: DeletionRequestDto,
    description: "The request already pending.",
  })
  @ApiBadRequestResponse({
    type: ErrorResponseDto,
    example: { code: "VALIDATION_FAILED", message: "Validation failed" },
  })
  async createDeletionRequest(
    @Req() request: AuthenticatedRequest,
    @Body() body: CreateDeletionRequestDto,
    @Res({ passthrough: true }) reply: FastifyReply
  ): Promise<DeletionRequestDto> {
    const result = await this.requestDeletion.execute(
      request.userId,
      body.reason
    );
    reply.status(result.created ? 201 : 200);
    return {
      id: result.request.id,
      status: result.request.status,
      createdAt: result.request.createdAt.toISOString(),
    };
  }
}
