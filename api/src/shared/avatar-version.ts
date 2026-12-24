import { createHash } from "node:crypto";

/**
 * What clients see instead of the storage path of a profile picture: an opaque
 * value that changes with every new picture. Null when there is none.
 */
export function avatarVersion(storagePath: string | null): string | null {
  if (storagePath === null) return null;
  return createHash("sha256").update(storagePath).digest("hex").slice(0, 16);
}
