// Base for domain errors (NotFamilyMember, ShareExpired, ...). Presentation maps `code` -> HTTP status.
export abstract class DomainError extends Error {
  abstract readonly code: string;
}
