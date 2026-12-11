import {
  Controller,
  Get,
  Param,
  ParseUUIDPipe,
  Req,
  UseGuards,
} from "@nestjs/common";
import {
  ApiBearerAuth,
  ApiOperation,
  ApiParam,
  ApiResponse,
  ApiTags,
} from "@nestjs/swagger";
import { JwtAuthGuard } from "../../../modules/auth/presentation/jwt-auth.guard.js";
import { ErrorResponseDto } from "../../../shared/error-response.dto.js";
import {
  FamilyLocationsResponseDto,
  MemberLocationDto,
} from "./dto/family-locations-response.dto.js";
import {
  GetFamilyLocationsUseCase,
  MemberLocationResult,
} from "../application/get-family-locations.use-case.js";

type AuthenticatedRequest = { userId: string };

function toMemberDto(m: MemberLocationResult): MemberLocationDto {
  const dto = new MemberLocationDto();
  dto.userId = m.userId;
  dto.shareId = m.shareId;
  dto.status = m.status;
  dto.expiresAt = m.expiresAt;
  dto.lat = m.lat;
  dto.lon = m.lon;
  dto.accuracy = m.accuracy;
  dto.capturedAt = m.capturedAt;
  dto.receivedAt = m.receivedAt;
  dto.freshness = m.freshness;
  dto.accuracyLow = m.accuracyLow;
  dto.batteryPct = m.batteryPct;
  dto.statusText = m.statusText;
  dto.statusEmoji = m.statusEmoji;
  dto.statusExpiresAt = m.statusExpiresAt;
  return dto;
}

@ApiTags("family-locations")
@ApiBearerAuth()
@UseGuards(JwtAuthGuard)
@Controller("families")
export class FamilyLocationsController {
  constructor(private readonly getFamilyLocations: GetFamilyLocationsUseCase) {}

  /* GET /v1/families/:id/locations */
  @Get(":id/locations")
  @ApiOperation({ summary: "Get visible member locations for a family" })
  @ApiParam({ name: "id", description: "Family ID", format: "uuid" })
  @ApiResponse({
    status: 200,
    description:
      "Visible locations and the caller’s own shares. Stopped or expired shares return SHARING_OFF and null sample fields.",
    type: FamilyLocationsResponseDto,
  })
  @ApiResponse({
    status: 400,
    description: "VALIDATION_FAILED – invalid Family ID.",
    type: ErrorResponseDto,
  })
  @ApiResponse({
    status: 401,
    description: "Missing or invalid token.",
    type: ErrorResponseDto,
  })
  @ApiResponse({
    status: 404,
    description: "NOT_FOUND – caller is not a family member.",
    type: ErrorResponseDto,
  })
  async getFamilyLocationsHandler(
    @Req() req: AuthenticatedRequest,
    @Param("id", ParseUUIDPipe) id: string
  ): Promise<FamilyLocationsResponseDto> {
    const result = await this.getFamilyLocations.execute(req.userId, id);
    const dto = new FamilyLocationsResponseDto();
    dto.familyId = result.familyId;
    dto.serverTime = result.serverTime;
    dto.members = result.members.map(toMemberDto);
    return dto;
  }
}
