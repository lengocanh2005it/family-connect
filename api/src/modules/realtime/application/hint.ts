import { isUUID } from "class-validator";

/**
 * Hints tell a connected device that something changed; the device refetches over REST.
 * They carry ids and a time only, never content (contract: docs/contracts/realtime-hints.md).
 * Each type lists its fields exactly, and `toWireHint` copies only those fields.
 */
type Ids<K extends string> = { readonly [P in K]: string };

export type MessageCreatedHint = { type: "message.created" } & Ids<
  "familyId" | "conversationId" | "messageId"
> & { occurredAt: Date };
export type LocationUpdatedHint = { type: "location.updated" } & Ids<
  "familyId" | "profileId"
> & { occurredAt: Date };
export type MomentCreatedHint = { type: "moment.created" } & Ids<
  "familyId" | "momentId"
> & { occurredAt: Date };
export type NotificationCreatedHint = {
  type: "notification.created";
} & Ids<"notificationId"> & { occurredAt: Date };

/** Hints for every active member of one family. */
export type FamilyHint = MomentCreatedHint;
/** Hints for the members of one conversation. */
export type ConversationHint = MessageCreatedHint;
/**
 * Hints for named profiles only. A location can be shared with only some members,
 * so `location.updated` goes to the share's recipients, not to the whole family.
 */
export type ProfileHint = NotificationCreatedHint | LocationUpdatedHint;
export type Hint = FamilyHint | ConversationHint | ProfileHint;

type IdFields<H extends Hint> = Exclude<keyof H, "type" | "occurredAt">;

const ID_FIELDS: {
  [T in Hint["type"]]: IdFields<Extract<Hint, { type: T }>>[];
} = {
  "message.created": ["familyId", "conversationId", "messageId"],
  "location.updated": ["familyId", "profileId"],
  "moment.created": ["familyId", "momentId"],
  "notification.created": ["notificationId"],
};

/** Version of the hint payload, sent as `data.v`. Bump only for a breaking change. */
export const HINT_VERSION = 1;

type WireOf<H extends Hint> = {
  readonly v: typeof HINT_VERSION;
  readonly type: H["type"];
  readonly occurredAt: string;
} & Pick<H, IdFields<H>>;

/** The `data` of a hint frame: exactly the version, type, ids and time of one hint type. */
export type WireHint = {
  [T in Hint["type"]]: WireOf<Extract<Hint, { type: T }>>;
}[Hint["type"]];

export function toWireHint(hint: Hint): WireHint {
  const wire: Record<string, unknown> = { v: HINT_VERSION, type: hint.type };
  for (const field of ID_FIELDS[hint.type] as string[]) {
    const id = (hint as unknown as Record<string, unknown>)[field];
    if (typeof id !== "string" || !isUUID(id)) {
      throw new TypeError(`Hint ${hint.type}: ${field} must be a UUID`);
    }
    wire[field] = id;
  }
  wire.occurredAt = hint.occurredAt.toISOString();
  return wire as WireHint;
}
