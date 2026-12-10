/**
 * ShareSession – domain entity.
 *
 * Layer: domain  (pure TypeScript – NO Prisma, NestJS, or infra imports)
 *
 * A ShareSession represents a time-limited, revocable commitment by an owner
 * to share their location with selected recipients (or the whole family).
 *
 * Invariants:
 *   • `isActive(now)` is false whenever revokedAt is set, regardless of expiry.
 *   • `expiresAt === now` is treated as expired (strict inequality: active iff now < expiresAt).
 */

/** Branded string type – prevents mixing raw string IDs with ShareSession IDs. */
export type ShareSessionId = string & { readonly __brand: "ShareSessionId" };

export interface ShareSessionProps {
  readonly id: ShareSessionId;
  readonly ownerId: string;
  readonly familyId: string;
  /** Server-side wall-clock time when the session automatically ends. */
  readonly expiresAt: Date;
  /** Set when an OWNER or the sharer manually stops the session. Null otherwise. */
  readonly revokedAt: Date | null;
}

export type ShareStatus = "ACTIVE" | "STOPPED" | "EXPIRED";

export function getShareStatus(
  share: Pick<ShareSessionProps, "expiresAt" | "revokedAt"> & {
    state?: string;
  },
  now: Date
): ShareStatus {
  if (share.revokedAt !== null || share.state === "STOPPED") return "STOPPED";
  if (share.state === "EXPIRED" || !(now < share.expiresAt)) return "EXPIRED";
  return "ACTIVE";
}

export class ShareSession {
  readonly id: ShareSessionId;
  readonly ownerId: string;
  readonly familyId: string;
  readonly expiresAt: Date;
  readonly revokedAt: Date | null;

  constructor(props: ShareSessionProps) {
    this.id = props.id;
    this.ownerId = props.ownerId;
    this.familyId = props.familyId;
    this.expiresAt = props.expiresAt;
    this.revokedAt = props.revokedAt;
  }

  /**
   * Returns `true` iff the session is currently active at the given server time.
   *
   * A session is active when **both** conditions hold:
   *   1. it has NOT been revoked (`revokedAt === null`), AND
   *   2. it has NOT expired (`now < expiresAt`)
   *
   * Time must come from the server `Clock` port, never the client's clock.
   */
  isActive(now: Date): boolean {
    return getShareStatus(this, now) === "ACTIVE";
  }

  /** Convenience: returns true iff the session was explicitly revoked. */
  get isRevoked(): boolean {
    return this.revokedAt !== null;
  }

  /** Convenience: returns true iff the session has passed its expiry time. */
  isExpired(now: Date): boolean {
    return now >= this.expiresAt;
  }
}
