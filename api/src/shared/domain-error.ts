// Base for domain errors (NotFamilyMember, ShareExpired, ...). Presentation maps `code` -> HTTP status.
export abstract class DomainError extends Error {
  abstract readonly code: string;
}

// `code` is typed `string` (not a literal) so module errors can subclass and refine it, e.g. SHARE_EXPIRED extends GoneError.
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
