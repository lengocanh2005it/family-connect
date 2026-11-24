import {
  Body,
  Controller,
  HttpCode,
  HttpStatus,
  Param,
  Patch,
  Post,
  Put,
} from "@nestjs/common";
import {
  ApiBearerAuth,
  ApiBody,
  ApiOperation,
  ApiParam,
  ApiResponse,
  ApiTags,
} from "@nestjs/swagger";
import { ErrorResponseDto } from "../../../shared/error-response.dto.js";
import { CreateShareDto } from "./dto/create-share.dto.js";
import { PublishLocationDto } from "./dto/publish-location.dto.js";
import { ShareResponseDto } from "./dto/share-response.dto.js";
import { UpdateShareDto } from "./dto/update-share.dto.js";

@ApiTags("location-shares")
@ApiBearerAuth()
@Controller("shares")
export class LocationSharesController {
  /* POST /v1/shares */
  @Post()
  @HttpCode(HttpStatus.CREATED)
  @ApiOperation({ summary: "Start sharing your location with a family" })
  @ApiBody({ type: CreateShareDto })
  @ApiResponse({
    status: 201,
    description: "Share created.",
    type: ShareResponseDto,
  })
  @ApiResponse({
    status: 400,
    description: "VALIDATION_ERROR.",
    type: ErrorResponseDto,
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
    status: 409,
    description: "SHARE_ALREADY_ACTIVE.",
    type: ErrorResponseDto,
  })
  createShare(@Body() _dto: CreateShareDto): ShareResponseDto {
    throw new Error("Not implemented");
  }

  /* PATCH /v1/shares/:id */
  @Patch(":id")
  @ApiOperation({ summary: "Update visibility or recipients of a share" })
  @ApiParam({ name: "id", description: "Share ID", format: "uuid" })
  @ApiBody({ type: UpdateShareDto })
  @ApiResponse({
    status: 200,
    description: "Share updated.",
    type: ShareResponseDto,
  })
  @ApiResponse({
    status: 400,
    description: "VALIDATION_ERROR.",
    type: ErrorResponseDto,
  })
  @ApiResponse({
    status: 401,
    description: "Missing or invalid token.",
    type: ErrorResponseDto,
  })
  @ApiResponse({
    status: 403,
    description: "NOT_SHARE_OWNER.",
    type: ErrorResponseDto,
  })
  @ApiResponse({
    status: 404,
    description: "SHARE_NOT_FOUND.",
    type: ErrorResponseDto,
  })
  @ApiResponse({
    status: 410,
    description: "SHARE_EXPIRED.",
    type: ErrorResponseDto,
  })
  updateShare(
    @Param("id") _id: string,
    @Body() _dto: UpdateShareDto
  ): ShareResponseDto {
    throw new Error("Not implemented");
  }

  /* PUT /v1/shares/:id/location */
  @Put(":id/location")
  @HttpCode(HttpStatus.NO_CONTENT)
  @ApiOperation({ summary: "Push a location sample to an active share" })
  @ApiParam({ name: "id", description: "Share ID", format: "uuid" })
  @ApiBody({ type: PublishLocationDto })
  @ApiResponse({ status: 204, description: "Sample accepted." })
  @ApiResponse({
    status: 400,
    description:
      "VALIDATION_ERROR / SEQ_NOT_MONOTONIC / BATTERY_PCT_OUT_OF_RANGE.",
    type: ErrorResponseDto,
  })
  @ApiResponse({
    status: 401,
    description: "Missing or invalid token.",
    type: ErrorResponseDto,
  })
  @ApiResponse({
    status: 403,
    description: "NOT_SHARE_OWNER.",
    type: ErrorResponseDto,
  })
  @ApiResponse({
    status: 404,
    description: "SHARE_NOT_FOUND.",
    type: ErrorResponseDto,
  })
  @ApiResponse({
    status: 410,
    description: "SHARE_REVOKED / SHARE_EXPIRED.",
    type: ErrorResponseDto,
  })
  publishLocation(
    @Param("id") _id: string,
    @Body() _dto: PublishLocationDto
  ): void {
    throw new Error("Not implemented");
  }

  /* POST /v1/shares/:id/stop */
  @Post(":id/stop")
  @HttpCode(HttpStatus.NO_CONTENT)
  @ApiOperation({ summary: "Stop sharing your location (idempotent)" })
  @ApiParam({ name: "id", description: "Share ID", format: "uuid" })
  @ApiResponse({ status: 204, description: "Share stopped." })
  @ApiResponse({
    status: 401,
    description: "Missing or invalid token.",
    type: ErrorResponseDto,
  })
  @ApiResponse({
    status: 403,
    description: "NOT_SHARE_OWNER.",
    type: ErrorResponseDto,
  })
  @ApiResponse({
    status: 404,
    description: "SHARE_NOT_FOUND.",
    type: ErrorResponseDto,
  })
  stopShare(@Param("id") _id: string): void {
    throw new Error("Not implemented");
  }
}
