// Base for domain errors (NotFamilyMember, ShareExpired, ...). Presentation maps `code` -> HTTP status.
export abstract class DomainError extends Error {
  abstract readonly code: string;
}

export class ForbiddenError extends DomainError {
  readonly code = "FORBIDDEN";
}

export class NotFoundError extends DomainError {
  readonly code = "NOT_FOUND";
}

export class ConflictError extends DomainError {
  readonly code = "CONFLICT";
}

export class GoneError extends DomainError {
  readonly code = "GONE";
}
