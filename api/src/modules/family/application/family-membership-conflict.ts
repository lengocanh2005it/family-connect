import { ConflictError } from "../../../shared/domain-error.js";

export class AlreadyInFamilyError extends ConflictError {
  override readonly code = "ALREADY_IN_FAMILY";

  constructor() {
    super("Already belongs to a Family");
  }
}

const ACTIVE_MEMBERSHIP_INDEX = "family_members_one_active_user_id_key";

export function isActiveFamilyMembershipUniqueError(error: unknown): boolean {
  if (typeof error !== "object" || error === null || !("code" in error)) {
    return false;
  }
  if (error.code !== "P2002" || !("meta" in error)) return false;
  const target = (error.meta as { target?: unknown } | undefined)?.target;
  if (
    (Array.isArray(target) && target.includes("user_id")) ||
    target === ACTIVE_MEMBERSHIP_INDEX
  ) {
    return true;
  }
  // With @prisma/adapter-pg, Prisma may leave meta.target empty and put the
  // violated index name in meta.driverAdapterError.cause.constraint.index.
  const adapterError = (
    error.meta as
      | {
          driverAdapterError?: { cause?: { constraint?: { index?: unknown } } };
        }
      | undefined
  )?.driverAdapterError;
  return adapterError?.cause?.constraint?.index === ACTIVE_MEMBERSHIP_INDEX;
}
