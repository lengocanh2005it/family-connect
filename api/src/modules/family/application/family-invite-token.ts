import { createHash } from "node:crypto";

const canonical = /^[0-9A-HJKMNP-TV-Z]{16}$/;

export function hashInviteToken(canonicalToken: string): string {
  return createHash("sha256").update(canonicalToken).digest("hex");
}

// Typed codes may be lowercase, grouped with hyphens or spaces, and use the
// Crockford look-alikes O, I and L. Returns null when no canonical token remains.
export function normalizeInviteToken(input: string): string | null {
  const token = input
    .toUpperCase()
    .replace(/[\s-]/g, "")
    .replace(/O/g, "0")
    .replace(/[IL]/g, "1");
  return canonical.test(token) ? token : null;
}
