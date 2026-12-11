import {
  ArgumentsHost,
  Catch,
  ExceptionFilter,
  HttpException,
  Logger,
} from "@nestjs/common";
import {
  ConflictError,
  DomainError,
  ForbiddenError,
  GoneError,
  NotFoundError,
  PayloadTooLargeError,
  UnauthorizedError,
  ValidationError,
} from "../shared/domain-error.js";
import { RateLimitExceeded } from "../shared/rate-limit.guard.js";
import { AppUpdateRequiredError } from "./app-update-required.error.js";

// Domain error classes keep their `code`; this map only supplies the HTTP status (docs/srs/06-technical-architecture.md 6.6).
const DOMAIN_STATUS: Array<[new (message?: string) => DomainError, number]> = [
  [ValidationError, 400],
  [UnauthorizedError, 401],
  [ForbiddenError, 403],
  [NotFoundError, 404],
  [ConflictError, 409],
  [GoneError, 410],
  [PayloadTooLargeError, 413],
];

// Contract codes from issue #75. Every other failure is 500 INTERNAL_SERVER_ERROR.
const HTTP_ENVELOPES: Record<number, { code: string; message: string }> = {
  400: { code: "VALIDATION_FAILED", message: "Validation failed" },
  401: { code: "UNAUTHORIZED", message: "Unauthorized" },
  404: { code: "NOT_FOUND", message: "Not found" },
  413: { code: "PAYLOAD_TOO_LARGE", message: "Payload too large" },
  // A mounted route whose implementation lands in a later PR.
  501: { code: "NOT_IMPLEMENTED", message: "Not implemented" },
};

// Single source of the error body: always exactly { code, message } (ADR 0001).
@Catch()
export class HttpExceptionFilter implements ExceptionFilter {
  private readonly logger = new Logger(HttpExceptionFilter.name);

  catch(exception: unknown, host: ArgumentsHost): void {
    const http = host.switchToHttp();
    const response = http.getResponse<{
      header(name: string, value: string): void;
      status(code: number): { send(body: unknown): void };
    }>();
    const route = http.getRequest<{ routeOptions?: { url?: string } }>()
      .routeOptions?.url;
    const domain = DOMAIN_STATUS.find(
      ([errorClass]) => exception instanceof errorClass
    );
    let status: number;
    let body: { code: string; message: string };

    if (domain && exception instanceof DomainError) {
      status = domain[1];
      body = { code: exception.code, message: exception.message };
    } else if (exception instanceof RateLimitExceeded) {
      status = 429;
      body = { code: "TOO_MANY_REQUESTS", message: exception.message };
      response.header("Retry-After", String(exception.retryAfter));
    } else if (exception instanceof AppUpdateRequiredError) {
      status = 426;
      body = { code: exception.code, message: exception.message };
    } else if (
      exception instanceof HttpException &&
      [413, 415].includes(exception.getStatus()) &&
      (route?.startsWith("/v1/auth/") ||
        route === "/v1/me" ||
        route === "/v1/families" ||
        route === "/v1/families/:id/invites" ||
        route === "/v1/invites/claim" ||
        route === "/v1/invites/preview")
    ) {
      // Fastify can reject request bodies before DTO validation runs.
      status = 400;
      body = HTTP_ENVELOPES[400]!;
    } else if (
      exception instanceof HttpException &&
      HTTP_ENVELOPES[exception.getStatus()]
    ) {
      status = exception.getStatus();
      body = HTTP_ENVELOPES[status]!;
    } else if (
      exception !== null &&
      typeof exception === "object" &&
      "statusCode" in exception &&
      ((exception as { statusCode?: unknown }).statusCode === 400 ||
        (exception as { statusCode?: unknown }).statusCode === 413)
    ) {
      // Fastify-native malformed JSON (400) or multipart size limit (413).
      const fastifyStatus = (exception as { statusCode: 400 | 413 }).statusCode;
      status = fastifyStatus;
      body = HTTP_ENVELOPES[fastifyStatus]!;
    } else {
      status = 500;
      body = {
        code: "INTERNAL_SERVER_ERROR",
        message: "Internal server error",
      };
      this.logger.error(
        exception instanceof Error ? exception.stack : String(exception)
      );
    }

    response.status(status).send(body);
  }
}
