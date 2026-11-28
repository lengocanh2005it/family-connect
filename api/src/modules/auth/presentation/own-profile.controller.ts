import { Body, Controller, Get, Patch, Req, UseGuards } from "@nestjs/common";
import {
  ApiBadRequestResponse,
  ApiBearerAuth,
  ApiOkResponse,
  ApiOperation,
  ApiTags,
  ApiUnauthorizedResponse,
} from "@nestjs/swagger";
import { ErrorResponseDto } from "../../../shared/error-response.dto.js";
import {
  GetOwnProfileUseCase,
  UpdateOwnProfileUseCase,
} from "../application/own-profile.use-cases.js";
import {
  ApiClientVersionHeaders,
  ApiUpgradeRequiredResponse,
} from "./auth.openapi.js";
import { OwnProfileDto, UpdateOwnProfileDto } from "./dto/own-profile.dto.js";
import { JwtAuthGuard } from "./jwt-auth.guard.js";

type AuthenticatedRequest = { userId: string };

@ApiTags("profile")
@ApiBearerAuth()
@ApiClientVersionHeaders()
@ApiUnauthorizedResponse({
  type: ErrorResponseDto,
  example: { code: "UNAUTHORIZED", message: "Unauthorized" },
})
@ApiUpgradeRequiredResponse()
@UseGuards(JwtAuthGuard)
@Controller("me")
export class OwnProfileController {
  constructor(
    private readonly getOwnProfile: GetOwnProfileUseCase,
    private readonly updateOwnProfile: UpdateOwnProfileUseCase
  ) {}

  @Get()
  @ApiOperation({ summary: "Get the caller's Profile" })
  @ApiOkResponse({ type: OwnProfileDto })
  get(@Req() request: AuthenticatedRequest) {
    return this.getOwnProfile.execute(request.userId);
  }

  @Patch()
  @ApiOperation({ summary: "Update the caller's display name" })
  @ApiOkResponse({ type: OwnProfileDto })
  @ApiBadRequestResponse({
    type: ErrorResponseDto,
    example: { code: "VALIDATION_FAILED", message: "Validation failed" },
  })
  update(
    @Req() request: AuthenticatedRequest,
    @Body() body: UpdateOwnProfileDto
  ) {
    return this.updateOwnProfile.execute(request.userId, body.displayName);
  }
}
