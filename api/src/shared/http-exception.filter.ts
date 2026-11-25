import {
  ArgumentsHost,
  Catch,
  ExceptionFilter,
  HttpException,
  HttpStatus,
  Logger,
} from "@nestjs/common";
import {
  ForbiddenError,
  NotFoundError,
  ConflictError,
  GoneError,
} from "./domain-error.js";

@Catch()
export class HttpExceptionFilter implements ExceptionFilter {
  private readonly logger = new Logger(HttpExceptionFilter.name);

  catch(exception: unknown, host: ArgumentsHost): void {
    const response = host
      .switchToHttp()
      .getResponse<{ status(code: number): { send(body: unknown): void } }>();
    let status: number;
    let code: string;
    let message: string;

    if (exception instanceof ForbiddenError)
      [status, code, message] = [403, exception.code, exception.message];
    else if (exception instanceof NotFoundError)
      [status, code, message] = [404, exception.code, exception.message];
    else if (exception instanceof ConflictError)
      [status, code, message] = [409, exception.code, exception.message];
    else if (exception instanceof GoneError)
      [status, code, message] = [410, exception.code, exception.message];
    else if (
      exception instanceof HttpException &&
      exception.getStatus() === HttpStatus.UNAUTHORIZED
    ) {
      [status, code, message] = [401, "UNAUTHORIZED", "Unauthorized"];
    } else if (
      exception instanceof HttpException &&
      exception.getStatus() === HttpStatus.BAD_REQUEST
    ) {
      [status, code, message] = [400, "VALIDATION_FAILED", "Validation failed"];
    } else if (
      exception instanceof HttpException &&
      exception.getStatus() === HttpStatus.NOT_FOUND
    ) {
      [status, code, message] = [404, "NOT_FOUND", "Not found"];
    } else {
      status = 500;
      code = "INTERNAL_SERVER_ERROR";
      message = "Internal server error";
      this.logger.error(
        exception instanceof Error ? exception.stack : String(exception)
      );
    }

    response.status(status).send({ code, message });
  }
}
