/**
 * The key that makes two names "the same place" for one creator (F08 duplicate
 * rule): Unicode-normalized, trimmed, inner spaces collapsed, lower case.
 */
export function placeNameKey(name: string): string {
  return name.normalize("NFC").trim().replace(/\s+/gu, " ").toLowerCase();
}
