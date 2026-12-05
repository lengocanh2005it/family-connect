import { ConflictError } from "../../../shared/domain-error.js";

export class AlreadyInFamilyError extends ConflictError {
  override readonly code = "ALREADY_IN_FAMILY";

  constructor() {
    super("Already belongs to a Family");
  }
}

export function isUniqueConstraintError(error: unknown): boolean {
  return (
    typeof error === "object" &&
    error !== null &&
    "code" in error &&
    error.code === "P2002"
  );
}
