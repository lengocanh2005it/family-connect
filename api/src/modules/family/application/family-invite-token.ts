import { createHash } from "node:crypto";
import { ValidationError } from "../../../shared/domain-error.js";

export const familyInviteTokenAlphabet = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
export const familyInviteTokenLength = 16;
export const familyInviteTokenPattern = `^[${familyInviteTokenAlphabet}]{${familyInviteTokenLength}}$`;
const canonicalPattern = new RegExp(familyInviteTokenPattern);

export function normalizeFamilyInviteToken(token: string): string {
  const input = token.trim();
  if (!/^[a-zA-Z0-9-]+$/.test(input)) throw new ValidationError();

  const canonical = input
    .replaceAll("-", "")
    .toUpperCase()
    .replaceAll("O", "0")
    .replace(/[IL]/g, "1");
  if (!canonicalPattern.test(canonical)) throw new ValidationError();
  return canonical;
}

export function hashFamilyInviteToken(token: string): string {
  return createHash("sha256").update(token).digest("hex");
}
