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
} from "./domain-error.js";

// Subclasses (e.g. ShareExpired extends GoneError) inherit the status of their base.
const DOMAIN_STATUS: Array<[new (message?: string) => DomainError, number]> = [
  [ForbiddenError, 403],
  [NotFoundError, 404],
  [ConflictError, 409],
  [GoneError, 410],
];

const HTTP_ENVELOPES: Record<number, { code: string; message: string }> = {
  400: { code: "VALIDATION_FAILED", message: "Validation failed" },
  401: { code: "UNAUTHORIZED", message: "Unauthorized" },
  403: { code: "FORBIDDEN", message: "Forbidden" },
  404: { code: "NOT_FOUND", message: "Not found" },
  409: { code: "CONFLICT", message: "Conflict" },
  410: { code: "GONE", message: "Gone" },
};

// Nest HttpException, or a Fastify-native error (e.g. malformed JSON) carrying a 4xx statusCode.
function clientErrorStatus(exception: unknown): number | undefined {
  const status =
    exception instanceof HttpException
      ? exception.getStatus()
      : (exception as { statusCode?: unknown } | null)?.statusCode;
  return typeof status === "number" && status >= 400 && status < 500
    ? status
    : undefined;
}

// Single source of the error body: always exactly { code, message } (ADR 0001).
@Catch()
export class HttpExceptionFilter implements ExceptionFilter {
  private readonly logger = new Logger(HttpExceptionFilter.name);

  catch(exception: unknown, host: ArgumentsHost): void {
    const response = host
      .switchToHttp()
      .getResponse<{ status(code: number): { send(body: unknown): void } }>();
    const domain = DOMAIN_STATUS.find(
      ([errorClass]) => exception instanceof errorClass
    );
    const clientStatus = clientErrorStatus(exception);
    let status: number;
    let body: { code: string; message: string };

    if (domain && exception instanceof DomainError) {
      status = domain[1];
      body = { code: exception.code, message: exception.message };
    } else if (clientStatus !== undefined) {
      status = clientStatus;
      body = HTTP_ENVELOPES[clientStatus] ?? {
        code: "REQUEST_FAILED",
        message: "Request failed",
      };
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
