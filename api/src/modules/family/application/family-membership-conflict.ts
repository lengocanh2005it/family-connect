import { ConflictError } from "../../../shared/domain-error.js";

export class AlreadyInFamilyError extends ConflictError {
  override readonly code = "ALREADY_IN_FAMILY";

  constructor() {
    super("Already belongs to a Family");
  }
}

export function isActiveFamilyMembershipUniqueError(error: unknown): boolean {
  if (typeof error !== "object" || error === null || !("code" in error)) {
    return false;
  }
  if (error.code !== "P2002" || !("meta" in error)) return false;
  const target = (error.meta as { target?: unknown } | undefined)?.target;
  return (
    (Array.isArray(target) && target.includes("user_id")) ||
    target === "family_members_one_active_user_id_key"
  );
}
