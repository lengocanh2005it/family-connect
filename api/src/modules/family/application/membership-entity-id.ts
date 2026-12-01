import { uuidV5 } from "../../../shared/uuid-v5.js";

/** Fixed namespace for membership ids. Changing it re-keys every MEMBER_JOINED row. */
const MEMBERSHIP_NAMESPACE = "5d1c3f0e-6b0a-4c62-9a7e-0f6c2b8e4a31";

/**
 * Stable id of one (family, user) membership. `family_members` has a
 * composite key and no id column, so MEMBER_JOINED uses this as its entity:
 * joining another family is a new event, rejoining the same family is not.
 */
export function membershipEntityId(familyId: string, userId: string): string {
  return uuidV5(`${familyId}:${userId}`, MEMBERSHIP_NAMESPACE);
}
