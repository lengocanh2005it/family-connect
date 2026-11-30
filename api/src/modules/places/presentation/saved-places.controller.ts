import {
  applyDecorators,
  Body,
  Controller,
  Delete,
  Get,
  HttpCode,
  HttpStatus,
  Param,
  ParseUUIDPipe,
  Patch,
  Post,
  Req,
  Res,
  UseGuards,
} from "@nestjs/common";
import {
  ApiBearerAuth,
  ApiCreatedResponse,
  ApiNoContentResponse,
  ApiOkResponse,
  ApiOperation,
  ApiParam,
  ApiResponse,
  ApiTags,
} from "@nestjs/swagger";
import type { FastifyReply } from "fastify";
import { ErrorResponseDto } from "../../../shared/error-response.dto.js";
import { JwtAuthGuard } from "../../auth/presentation/jwt-auth.guard.js";
import type { SavedPlaceRecord } from "../application/saved-place.repository.js";
import { SavedPlacesUseCases } from "../application/saved-places.use-cases.js";
import {
  CreateSavedPlaceDto,
  SavedPlaceResponseDto,
  UpdateSavedPlaceDto,
} from "./dto/saved-place.dto.js";

type AuthenticatedRequest = { userId: string };

const Errors = (errors: Record<number, string>) =>
  applyDecorators(
    ...Object.entries(errors).map(([status, description]) =>
      ApiResponse({
        status: Number(status),
        description,
        type: ErrorResponseDto,
      })
    )
  );

const COMMON = {
  400: "VALIDATION_FAILED: malformed id, coordinates out of range or a bad name.",
  401: "Missing or invalid token.",
  404: "NOT_FOUND: no such family or place, the caller is not an active member, or the place is another member's PRIVATE place.",
};
const OWNER_ONLY = {
  403: "FORBIDDEN: the place is SHARED but was saved by another member.",
};
const NAME_TAKEN = {
  409: "PLACE_NAME_TAKEN: the caller already has a place with this name in the family. REQUEST_ID_REUSED: the requestId was used in another family.",
};

const toDto = (place: SavedPlaceRecord): SavedPlaceResponseDto => ({
  id: place.id,
  familyId: place.familyId,
  createdBy: place.createdBy,
  name: place.name,
  lat: place.lat,
  lon: place.lon,
  visibility: place.visibility,
  createdAt: place.createdAt.toISOString(),
  updatedAt: place.updatedAt.toISOString(),
});

@ApiTags("places")
@ApiBearerAuth()
@UseGuards(JwtAuthGuard)
@Controller("families/:id/places")
@ApiParam({ name: "id", description: "Family ID", format: "uuid" })
export class SavedPlacesController {
  constructor(private readonly places: SavedPlacesUseCases) {}

  @Post()
  @ApiOperation({
    summary: "Save a place picked on the map (F08)",
    description:
      "No GPS is needed: the client sends the picked point. Idempotent by requestId.",
  })
  @ApiCreatedResponse({ type: SavedPlaceResponseDto })
  @ApiOkResponse({
    type: SavedPlaceResponseDto,
    description: "A retry with the same requestId: the stored place.",
  })
  @Errors({ ...COMMON, ...NAME_TAKEN })
  async create(
    @Req() req: AuthenticatedRequest,
    @Param("id", ParseUUIDPipe) familyId: string,
    @Body() dto: CreateSavedPlaceDto,
    @Res({ passthrough: true }) reply: FastifyReply
  ): Promise<SavedPlaceResponseDto> {
    const { place, created } = await this.places.create({
      callerId: req.userId,
      familyId,
      ...dto,
    });
    reply.status(created ? 201 : 200);
    return toDto(place);
  }

  @Get()
  @ApiOperation({
    summary: "List the places the caller may see",
    description:
      "Every SHARED place of the family and the caller's own PRIVATE places, newest first.",
  })
  @ApiOkResponse({ type: [SavedPlaceResponseDto] })
  @Errors(COMMON)
  async list(
    @Req() req: AuthenticatedRequest,
    @Param("id", ParseUUIDPipe) familyId: string
  ): Promise<SavedPlaceResponseDto[]> {
    return (await this.places.list(req.userId, familyId)).map(toDto);
  }

  @Patch(":placeId")
  @ApiOperation({
    summary: "Rename, move or change the visibility of your place",
  })
  @ApiParam({ name: "placeId", format: "uuid" })
  @ApiOkResponse({ type: SavedPlaceResponseDto })
  @Errors({ ...COMMON, ...OWNER_ONLY, ...NAME_TAKEN })
  async update(
    @Req() req: AuthenticatedRequest,
    @Param("id", ParseUUIDPipe) familyId: string,
    @Param("placeId", ParseUUIDPipe) placeId: string,
    @Body() changes: UpdateSavedPlaceDto
  ): Promise<SavedPlaceResponseDto> {
    return toDto(
      await this.places.update({
        callerId: req.userId,
        familyId,
        placeId,
        changes,
      })
    );
  }

  @Delete(":placeId")
  @HttpCode(HttpStatus.NO_CONTENT)
  @ApiOperation({ summary: "Delete your place" })
  @ApiParam({ name: "placeId", format: "uuid" })
  @ApiNoContentResponse({ description: "Deleted." })
  @Errors({ ...COMMON, ...OWNER_ONLY })
  async delete(
    @Req() req: AuthenticatedRequest,
    @Param("id", ParseUUIDPipe) familyId: string,
    @Param("placeId", ParseUUIDPipe) placeId: string
  ): Promise<void> {
    await this.places.delete({ callerId: req.userId, familyId, placeId });
  }
}
