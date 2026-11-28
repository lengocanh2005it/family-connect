import {
  Body,
  Controller,
  Get,
  Param,
  ParseUUIDPipe,
  Post,
  Req,
  Res,
  UseGuards,
} from "@nestjs/common";
import {
  ApiBadRequestResponse,
  ApiBearerAuth,
  ApiConflictResponse,
  ApiCreatedResponse,
  ApiHeader,
  ApiNotFoundResponse,
  ApiOkResponse,
  ApiOperation,
  ApiParam,
  ApiResponse,
  ApiTags,
  ApiUnauthorizedResponse,
} from "@nestjs/swagger";
import type { FastifyReply } from "fastify";
import { ErrorResponseDto } from "../../../shared/error-response.dto.js";
import { JwtAuthGuard } from "../../auth/presentation/jwt-auth.guard.js";
import { GetFamilyUseCase } from "../application/get-family.use-case.js";
import {
  CreateFamilyUseCase,
  ListFamilyMembersUseCase,
  ListMyFamiliesUseCase,
} from "../application/family-management.use-cases.js";
import { CreateFamilyDto } from "./dto/create-family.dto.js";
import {
  FamilyMemberDto,
  FamilyResponseDto,
  MyFamilyDto,
} from "./dto/family-response.dto.js";

type AuthenticatedRequest = { userId: string };
const badRequest = {
  type: ErrorResponseDto,
  example: { code: "VALIDATION_FAILED", message: "Validation failed" },
};
const notFound = {
  type: ErrorResponseDto,
  example: { code: "NOT_FOUND", message: "Not found" },
};

@ApiTags("families")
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
@Controller("families")
export class FamilyController {
  constructor(
    private readonly getFamily: GetFamilyUseCase,
    private readonly createFamily: CreateFamilyUseCase,
    private readonly listFamilies: ListMyFamiliesUseCase,
    private readonly listMembers: ListFamilyMembersUseCase
  ) {}

  @Post()
  @ApiOperation({
    summary: "Create a Family and its active Owner membership",
    description:
      "The request ID belongs to the caller's Profile. Retry with the original trimmed name. If the caller lost active membership or the Family was dissolved, the retry returns 404 before the name is compared.",
  })
  @ApiCreatedResponse({ type: FamilyResponseDto })
  @ApiOkResponse({
    type: FamilyResponseDto,
    description: "Existing Family for a matching retry.",
  })
  @ApiBadRequestResponse(badRequest)
  @ApiNotFoundResponse(notFound)
  @ApiConflictResponse({
    type: ErrorResponseDto,
    example: {
      code: "REQUEST_ID_CONFLICT",
      message: "Request ID was used with a different name",
    },
  })
  async create(
    @Req() request: AuthenticatedRequest,
    @Body() body: CreateFamilyDto,
    @Res({ passthrough: true }) reply: FastifyReply
  ): Promise<FamilyResponseDto> {
    const result = await this.createFamily.execute({
      profileId: request.userId,
      requestId: body.requestId,
      name: body.name,
    });
    reply.status(result.created ? 201 : 200);
    return result.family;
  }

  @Get()
  @ApiOperation({
    summary: "List the caller's active Family memberships",
    description:
      "Newest joined first. An empty list is returned when the caller has no active memberships.",
  })
  @ApiOkResponse({ type: [MyFamilyDto] })
  list(@Req() request: AuthenticatedRequest) {
    return this.listFamilies.execute(request.userId);
  }

  @Get(":id")
  @ApiOperation({ summary: "Get a family the caller belongs to" })
  @ApiParam({ name: "id", description: "Family ID", format: "uuid" })
  @ApiResponse({ status: 200, type: FamilyResponseDto })
  @ApiBadRequestResponse(badRequest)
  @ApiNotFoundResponse(notFound)
  get(
    @Param("id", ParseUUIDPipe) familyId: string,
    @Req() request: AuthenticatedRequest
  ): Promise<FamilyResponseDto> {
    return this.getFamily.execute(request.userId, familyId);
  }

  @Get(":id/members")
  @ApiOperation({
    summary: "List active members of a Family the caller belongs to",
    description:
      "Owner first, then other active members by join time. userId is the member's Profile ID.",
  })
  @ApiParam({ name: "id", description: "Family ID", format: "uuid" })
  @ApiOkResponse({ type: [FamilyMemberDto] })
  @ApiBadRequestResponse(badRequest)
  @ApiNotFoundResponse(notFound)
  members(
    @Param("id", ParseUUIDPipe) familyId: string,
    @Req() request: AuthenticatedRequest
  ) {
    return this.listMembers.execute(request.userId, familyId);
  }
}
