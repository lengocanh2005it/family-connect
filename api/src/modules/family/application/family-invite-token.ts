import { createHash } from "node:crypto";
import { ValidationError } from "../../../shared/domain-error.js";

export function normalizeFamilyInviteToken(token: string): string {
  const input = token.trim();
  if (!/^[a-zA-Z0-9-]+$/.test(input)) throw new ValidationError();

  const canonical = input
    .replaceAll("-", "")
    .toUpperCase()
    .replaceAll("O", "0")
    .replace(/[IL]/g, "1");
  if (!/^[0-9A-HJKMNP-TV-Z]{16}$/.test(canonical)) throw new ValidationError();
  return canonical;
}

export function hashFamilyInviteToken(token: string): string {
  return createHash("sha256").update(token).digest("hex");
}
