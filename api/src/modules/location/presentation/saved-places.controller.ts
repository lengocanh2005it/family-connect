import {
  Body,
  Controller,
  Delete,
  Get,
  HttpCode,
  Param,
  ParseUUIDPipe,
  Patch,
  Post,
  Query,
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
  ApiTags,
} from "@nestjs/swagger";
import type { FastifyReply } from "fastify";
import { JwtAuthGuard } from "../../auth/presentation/jwt-auth.guard.js";
import { ApiErrorResponses } from "../../../shared/api-error-responses.js";
import { SavedPlacesService } from "../application/saved-places.service.js";
import {
  CheckinPageDto,
  CheckinQueryDto,
  CheckinResponseDto,
  CreateCheckinDto,
  PlaceInputDto,
  PlaceResponseDto,
  UpdatePlaceDto,
} from "./dto/saved-places.dto.js";

type AuthenticatedRequest = { userId: string };

@ApiTags("saved-places", "checkins")
@ApiBearerAuth()
@ApiParam({ name: "id", format: "uuid" })
@ApiErrorResponses({
  400: "VALIDATION_FAILED",
  401: "UNAUTHORIZED",
  404: "NOT_FOUND",
})
@UseGuards(JwtAuthGuard)
@Controller("families/:id")
export class SavedPlacesController {
  constructor(private readonly places: SavedPlacesService) {}

  @Post("places")
  @ApiCreatedResponse({ type: PlaceResponseDto })
  @ApiErrorResponses({ 409: "CONFLICT — duplicate place in the same audience" })
  create(
    @Param("id", ParseUUIDPipe) familyId: string,
    @Req() { userId }: AuthenticatedRequest,
    @Body() input: PlaceInputDto
  ) {
    return this.places.create({ familyId, userId }, input);
  }

  @Get("places")
  @ApiOkResponse({ type: [PlaceResponseDto] })
  list(
    @Param("id", ParseUUIDPipe) familyId: string,
    @Req() { userId }: AuthenticatedRequest
  ) {
    return this.places.list({ familyId, userId });
  }

  @Get("places/:placeId")
  @ApiParam({ name: "placeId", format: "uuid" })
  @ApiOkResponse({ type: PlaceResponseDto })
  get(
    @Param("id", ParseUUIDPipe) familyId: string,
    @Req() { userId }: AuthenticatedRequest,
    @Param("placeId", ParseUUIDPipe) placeId: string
  ) {
    return this.places.get({ familyId, userId }, placeId);
  }

  @Patch("places/:placeId")
  @ApiOperation({ summary: "Update a saved place as its creator" })
  @ApiParam({ name: "placeId", format: "uuid" })
  @ApiOkResponse({ type: PlaceResponseDto })
  @ApiErrorResponses({ 409: "CONFLICT — duplicate place in the same audience" })
  update(
    @Param("id", ParseUUIDPipe) familyId: string,
    @Req() { userId }: AuthenticatedRequest,
    @Param("placeId", ParseUUIDPipe) placeId: string,
    @Body() input: UpdatePlaceDto
  ) {
    return this.places.update({ familyId, userId }, placeId, input);
  }

  @Delete("places/:placeId")
  @ApiOperation({ summary: "Delete a saved place as its creator" })
  @ApiParam({ name: "placeId", format: "uuid" })
  @ApiNoContentResponse()
  @HttpCode(204)
  remove(
    @Param("id", ParseUUIDPipe) familyId: string,
    @Req() { userId }: AuthenticatedRequest,
    @Param("placeId", ParseUUIDPipe) placeId: string
  ) {
    return this.places.remove({ familyId, userId }, placeId);
  }

  @Post("checkins")
  @ApiOperation({
    summary: "Record a manual check-in or check-out",
    description:
      "Replay the same requestId, placeId and type to return the original event. Reusing the requestId with another placeId or type returns 409 REQUEST_ID_CONFLICT. Distinct request IDs record distinct manual actions.",
  })
  @ApiCreatedResponse({ type: CheckinResponseDto })
  @ApiOkResponse({
    type: CheckinResponseDto,
    description: "Replay of a recorded action.",
  })
  @ApiErrorResponses({ 409: "REQUEST_ID_CONFLICT" })
  async checkin(
    @Param("id", ParseUUIDPipe) familyId: string,
    @Req() { userId }: AuthenticatedRequest,
    @Body() input: CreateCheckinDto,
    @Res({ passthrough: true }) reply: FastifyReply
  ) {
    const { event, created } = await this.places.checkin(
      { familyId, userId },
      input
    );
    if (!created) reply.status(200);
    return event;
  }

  @Get("checkins")
  @ApiOperation({
    summary: "List visible check-ins newest first",
    description:
      "Use nextCursor from the previous page. An unavailable cursor returns 404.",
  })
  @ApiOkResponse({ type: CheckinPageDto })
  timeline(
    @Param("id", ParseUUIDPipe) familyId: string,
    @Req() { userId }: AuthenticatedRequest,
    @Query() query: CheckinQueryDto
  ) {
    return this.places.timeline(
      { familyId, userId },
      query.cursor,
      query.limit
    );
  }
}
