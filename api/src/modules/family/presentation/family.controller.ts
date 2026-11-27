import {
  Controller,
  Get,
  Param,
  ParseUUIDPipe,
  Req,
  UseGuards,
} from "@nestjs/common";
import {
  ApiBadRequestResponse,
  ApiBearerAuth,
  ApiNotFoundResponse,
  ApiOperation,
  ApiParam,
  ApiResponse,
  ApiTags,
  ApiUnauthorizedResponse,
} from "@nestjs/swagger";
import { ErrorResponseDto } from "../../../shared/error-response.dto.js";
import { JwtAuthGuard } from "../../auth/presentation/jwt-auth.guard.js";
import { GetFamilyUseCase } from "../application/get-family.use-case.js";
import { FamilyResponseDto } from "./dto/family-response.dto.js";

type AuthenticatedRequest = { userId: string };

@ApiTags("families")
@ApiBearerAuth()
@UseGuards(JwtAuthGuard)
@Controller("families")
export class FamilyController {
  constructor(private readonly getFamily: GetFamilyUseCase) {}

  @Get(":id")
  @ApiOperation({ summary: "Get a family the caller belongs to" })
  @ApiParam({ name: "id", description: "Family ID", format: "uuid" })
  @ApiResponse({ status: 200, type: FamilyResponseDto })
  @ApiBadRequestResponse({
    type: ErrorResponseDto,
    example: { code: "VALIDATION_FAILED", message: "Validation failed" },
  })
  @ApiUnauthorizedResponse({
    type: ErrorResponseDto,
    example: { code: "UNAUTHORIZED", message: "Unauthorized" },
  })
  @ApiNotFoundResponse({
    type: ErrorResponseDto,
    example: { code: "NOT_FOUND", message: "Not found" },
  })
  get(
    @Param("id", ParseUUIDPipe) familyId: string,
    @Req() request: AuthenticatedRequest
  ): Promise<FamilyResponseDto> {
    return this.getFamily.execute(request.userId, familyId);
  }
}
