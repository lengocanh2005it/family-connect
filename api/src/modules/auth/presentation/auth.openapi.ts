import { applyDecorators, type Type } from "@nestjs/common";
import {
  ApiExtraModels,
  ApiHeader,
  ApiOperation,
  ApiResponse,
  ApiTags,
  getSchemaPath,
} from "@nestjs/swagger";
import type { OperationObject, ParameterObject } from "@nestjs/swagger";
import { ErrorResponseDto } from "../../../shared/error-response.dto.js";
import { AuthTokensDto, RegisteredProfileDto } from "./dto/auth.dto.js";

function jsonContent(model: Type<unknown>, example?: ErrorResponseDto) {
  return {
    "application/json": {
      schema: { $ref: getSchemaPath(model) },
      ...(example && { example }),
    },
  };
}

function errorResponse(description: string, code: string, message: string) {
  return {
    description,
    content: jsonContent(ErrorResponseDto, { code, message }),
  };
}

const unauthorized = (description: string) =>
  errorResponse(description, "UNAUTHORIZED", "Unauthorized");

const invalidInput = errorResponse(
  "The request body is invalid.",
  "VALIDATION_FAILED",
  "Validation failed"
);
const upgradeRequired = errorResponse(
  "When MIN_SUPPORTED_APP_VERSION is set, a missing or invalid Android platform or version header, or a version below the supported minimum, requires an update.",
  "APP_UPDATE_REQUIRED",
  "Minimum supported version is 1.0.0"
);
const issuedTokens = {
  description: "Replace the stored token pair with this response.",
  content: jsonContent(AuthTokensDto),
};
const clientVersionHeaders: ParameterObject[] = [
  {
    name: "X-Client-Platform",
    in: "header",
    required: true,
    description: "Android clients send android.",
    schema: { type: "string", enum: ["android"] },
  },
  {
    name: "X-Client-Version",
    in: "header",
    required: true,
    description: "Android clients send their versionName.",
    schema: { type: "string", example: "1.0.0" },
  },
];

export function ApiClientVersionHeaders() {
  return applyDecorators(
    ...clientVersionHeaders.map((header) => ApiHeader(header))
  );
}

export function ApiUpgradeRequiredResponse() {
  return ApiResponse({ status: 426, ...upgradeRequired });
}

export function ApiAuthContract() {
  return applyDecorators(
    ApiTags("auth"),
    ApiExtraModels(RegisteredProfileDto, AuthTokensDto, ErrorResponseDto),
    ApiClientVersionHeaders()
  );
}

function authOperation({ responses, ...operation }: OperationObject) {
  return applyDecorators(
    ApiOperation({ ...operation, security: [] }),
    ApiResponse({ status: 400, ...invalidInput }),
    ...Object.entries(responses).map(([status, response]) =>
      ApiResponse({ status: Number(status), ...response })
    )
  );
}

export const AuthOperation = {
  register: authOperation({
    operationId: "register",
    summary: "Register a Profile",
    description:
      "The internal demo allows a Profile to sign in immediately after registration. Public registration requires email verification.",
    responses: {
      201: {
        description: "Profile created. Open sign-in with the email prefilled.",
        content: jsonContent(RegisteredProfileDto),
      },
      409: errorResponse(
        "The normalized email is already registered.",
        "EMAIL_ALREADY_EXISTS",
        "Email already exists"
      ),
      426: upgradeRequired,
    },
  }),
  login: authOperation({
    operationId: "login",
    summary: "Start an Auth Session",
    description:
      "Each login starts an independent Auth Session with a fixed 30-day deadline.",
    responses: {
      200: issuedTokens,
      401: unauthorized("The email is unknown or the password is incorrect."),
      426: upgradeRequired,
    },
  }),
  refresh: authOperation({
    operationId: "refresh",
    summary: "Rotate an Auth Session's tokens",
    description:
      "A refresh token can be exchanged once. The server stores only its hash. Refresh preserves the session deadline and works after the access token expires. This route is exempt from the minimum Android version check.",
    responses: {
      200: issuedTokens,
      401: unauthorized(
        "The well-formed refresh token is unknown, expired, rotated, or revoked. After a rejected retry, clear both stored tokens and open sign-in."
      ),
    },
  }),
  logout: authOperation({
    operationId: "logout",
    summary: "End one Auth Session",
    description:
      "The server immediately rejects the session's credentials after logout, including tokens issued by a concurrent refresh. A rotated refresh token can identify the session even after the access token expires. This route is exempt from the minimum Android version check.",
    responses: {
      204: {
        description:
          "The session has ended or the well-formed token matched no session.",
      },
    },
  }),
};
