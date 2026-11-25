import { Controller, Get, Param } from "@nestjs/common";
import {
  ApiBearerAuth,
  ApiOperation,
  ApiParam,
  ApiResponse,
  ApiTags,
} from "@nestjs/swagger";
import { ErrorResponseDto } from "../../../shared/error-response.dto.js";
import { FamilyLocationsResponseDto } from "./dto/family-locations-response.dto.js";

@ApiTags("family-locations")
@ApiBearerAuth()
@Controller("families")
export class FamilyLocationsController {
  /* GET /v1/families/:id/locations */
  @Get(":id/locations")
  @ApiOperation({ summary: "Get visible member locations for a family" })
  @ApiParam({ name: "id", description: "Family ID", format: "uuid" })
  @ApiResponse({
    status: 200,
    description: "Visible locations.",
    type: FamilyLocationsResponseDto,
  })
  @ApiResponse({
    status: 401,
    description: "Missing or invalid token.",
    type: ErrorResponseDto,
  })
  @ApiResponse({
    status: 403,
    description: "NOT_FAMILY_MEMBER.",
    type: ErrorResponseDto,
  })
  @ApiResponse({
    status: 404,
    description: "FAMILY_NOT_FOUND.",
    type: ErrorResponseDto,
  })
  getFamilyLocations(@Param("id") _id: string): FamilyLocationsResponseDto {
    throw new Error("Not implemented");
  }
}
