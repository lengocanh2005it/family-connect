// Base for domain errors. Presentation maps `code` to an HTTP status (see presentation/http-exception.filter.ts).
export abstract class DomainError extends Error {
  abstract readonly code: string;
}

export class ValidationError extends DomainError {
  readonly code: string = "VALIDATION_FAILED";

  constructor(message = "Validation failed") {
    super(message);
  }
}

export class UnauthorizedError extends DomainError {
  readonly code = "UNAUTHORIZED";

  constructor() {
    super("Unauthorized");
  }
}

export class ForbiddenError extends DomainError {
  readonly code: string = "FORBIDDEN";
}

export class NotFoundError extends DomainError {
  readonly code: string = "NOT_FOUND";
}

export class ConflictError extends DomainError {
  readonly code: string = "CONFLICT";
}

export class GoneError extends DomainError {
  readonly code: string = "GONE";
}

export class PayloadTooLargeError extends DomainError {
  readonly code: string = "PAYLOAD_TOO_LARGE";
}

export class UnsupportedMediaTypeError extends DomainError {
  readonly code: string = "UNSUPPORTED_MEDIA_TYPE";
}
