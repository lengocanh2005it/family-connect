/** Sorted "<smaller>:<larger>" pair key for a DIRECT conversation (F17). */
export function directPairKey(userA: string, userB: string): string {
  return [userA.toLowerCase(), userB.toLowerCase()].sort().join(":");
}

/**
 * Key for a DIRECT thread created after an earlier thread for the same pair was
 * archived with left_at (#30): a fresh uniqueness suffix keeps the archived
 * thread distinct instead of reopening it.
 */
export function freshDirectPairKey(
  userA: string,
  userB: string,
  uniqueId: string
): string {
  return `${directPairKey(userA, userB)}:${uniqueId}`;
}
