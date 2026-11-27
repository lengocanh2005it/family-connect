import type { Type } from "@nestjs/common";
import { getSchemaPath } from "@nestjs/swagger";
import type {
  ContentObject,
  OperationObject,
  ParameterObject,
  PathItemObject,
  PathsObject,
  ResponseObject,
} from "@nestjs/swagger";
import { ErrorResponseDto } from "../../../shared/error-response.dto.js";
import {
  AuthTokensDto,
  LoginRequestDto,
  RefreshTokenRequestDto,
  RegisteredProfileDto,
  RegisterRequestDto,
} from "./dto/auth.dto.js";

export const authOpenApiModels = [
  RegisterRequestDto,
  LoginRequestDto,
  RefreshTokenRequestDto,
  RegisteredProfileDto,
  AuthTokensDto,
  ErrorResponseDto,
];

function jsonContent(
  model: Type<unknown>,
  example?: ErrorResponseDto
): ContentObject {
  return {
    "application/json": {
      schema: { $ref: getSchemaPath(model) },
      ...(example && { example }),
    },
  };
}

function errorResponse(
  description: string,
  code: string,
  message: string
): ResponseObject {
  return {
    description,
    content: jsonContent(ErrorResponseDto, { code, message }),
  };
}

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
    description: "Android clients send android.",
    schema: { type: "string", enum: ["android"] },
  },
  {
    name: "X-Client-Version",
    in: "header",
    description: "Android clients send their versionName.",
    schema: { type: "string", example: "1.0.0" },
  },
];

function authPost(
  model: Type<unknown>,
  operation: OperationObject
): PathItemObject {
  return {
    post: {
      ...operation,
      tags: ["auth"],
      security: [],
      parameters: clientVersionHeaders,
      requestBody: { required: true, content: jsonContent(model) },
      responses: { ...operation.responses, 400: invalidInput },
    },
  };
}

export const authOpenApiPaths = {
  "/v1/auth/register": authPost(RegisterRequestDto, {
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
  "/v1/auth/login": authPost(LoginRequestDto, {
    operationId: "login",
    summary: "Start an Auth Session",
    description:
      "Each login starts an independent Auth Session with a fixed 30-day deadline.",
    responses: {
      200: issuedTokens,
      401: errorResponse(
        "The email is unknown or the password is incorrect.",
        "UNAUTHORIZED",
        "Unauthorized"
      ),
      426: upgradeRequired,
    },
  }),
  "/v1/auth/refresh": authPost(RefreshTokenRequestDto, {
    operationId: "refresh",
    summary: "Rotate an Auth Session's tokens",
    description:
      "A refresh token can be exchanged once. The server stores only its hash. Refresh preserves the session deadline and works after the access token expires. This route is exempt from the minimum Android version check.",
    responses: {
      200: issuedTokens,
      401: errorResponse(
        "The refresh token is invalid, expired, rotated, or revoked. After a rejected retry, clear both stored tokens and open sign-in.",
        "UNAUTHORIZED",
        "Unauthorized"
      ),
    },
  }),
  "/v1/auth/logout": authPost(RefreshTokenRequestDto, {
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
} satisfies PathsObject;
