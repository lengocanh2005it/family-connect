import {
  Body,
  Controller,
  Get,
  HttpCode,
  Post,
  Req,
  UseGuards,
} from "@nestjs/common";
import {
  ApiBadRequestResponse,
  ApiBearerAuth,
  ApiNoContentResponse,
  ApiOkResponse,
  ApiOperation,
  ApiTags,
  ApiUnauthorizedResponse,
} from "@nestjs/swagger";
import { JwtAuthGuard } from "../../auth/presentation/jwt-auth.guard.js";
import {
  ApiClientVersionHeaders,
  ApiUpgradeRequiredResponse,
} from "../../auth/presentation/auth.openapi.js";
import { SkipMinimumAppVersion } from "../../../presentation/min-app-version.guard.js";
import { ErrorResponseDto } from "../../../shared/error-response.dto.js";
import { PrivacyRepository } from "../application/privacy.repository.js";
import {
  DeletionReceiptDto,
  PrivacyOverviewDto,
  RequestDeletionDto,
  StopAllSharingDto,
} from "./dto/privacy.dto.js";

@ApiTags("privacy")
@ApiBearerAuth()
@ApiClientVersionHeaders()
@ApiUnauthorizedResponse({ type: ErrorResponseDto })
@UseGuards(JwtAuthGuard)
@Controller("me")
export class PrivacyController {
  constructor(private readonly privacy: PrivacyRepository) {}

  @Get("privacy")
  @ApiOperation({
    summary:
      "Current location permissions for the caller, without emails, coordinates or view history",
  })
  @ApiOkResponse({ type: PrivacyOverviewDto })
  @ApiUpgradeRequiredResponse()
  overview(@Req() request: { userId: string }): Promise<PrivacyOverviewDto> {
    return this.privacy.overview(request.userId);
  }

  @Post("sharing/stop-all")
  @HttpCode(204)
  @SkipMinimumAppVersion
  @ApiOperation({
    summary:
      "Atomically stop all caller-owned shares; retries preserve later consent",
    description:
      "The command ID is Profile-scoped and retained for the Profile lifetime. Available during minimum-version rollouts.",
  })
  @ApiNoContentResponse()
  @ApiBadRequestResponse({ type: ErrorResponseDto })
  stopAll(
    @Req() request: { userId: string },
    @Body() body: StopAllSharingDto
  ): Promise<void> {
    return this.privacy.stopAll(request.userId, body.commandId);
  }

  @Post("deletion-requests")
  @HttpCode(200)
  @ApiOperation({
    summary:
      "Request manual deletion; never deletes data or ends Auth Sessions",
    description:
      "Returns the original request on retry, or the existing pending request for a new ID. Manual processing resolves requests. Already viewed, downloaded or captured data may remain with recipients.",
  })
  @ApiOkResponse({ type: DeletionReceiptDto })
  @ApiBadRequestResponse({ type: ErrorResponseDto })
  @ApiUpgradeRequiredResponse()
  requestDeletion(
    @Req() request: { userId: string },
    @Body() body: RequestDeletionDto
  ): Promise<DeletionReceiptDto> {
    return this.privacy.requestDeletion(request.userId, body.requestId);
  }
}
