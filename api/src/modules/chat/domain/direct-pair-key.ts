/** The same key for (a, b) and (b, a), so a pair has one DIRECT conversation. */
export function directPairKey(a: string, b: string): string {
  return [a.toLowerCase(), b.toLowerCase()].sort().join(":");
}
