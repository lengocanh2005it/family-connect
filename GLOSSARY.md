# Glossary

Single context. See `docs/adr/` for architectural decisions.

---

## ShareSession

A time-limited, revocable commitment by an **owner** to share their location with selected recipients (or the whole family).

A session is **active** iff:
- it has not been revoked (`revokedAt === null`), AND
- the current server time is strictly before `expiresAt` (`now < expiresAt`).

---

## LocationFreshness

The trustworthiness indicator computed **on the server** from the latest accepted `LocationSample`. Freshness is always derived from `received_at` (server clock); `captured_at` (client clock) is used only for plausibility.

| Status | Condition |
|---|---|
| `FRESH` | Active session **and** `received_at` ≤ 2 minutes ago |
| `STALE` | Active session **and** `received_at` > 2 minutes ago |
| `UNKNOWN` | Active session, but no sample yet or `captured_at` is implausible |
| `SHARING_OFF` | Session is expired or revoked |

`ACCURACY_LOW` is a **flag** (not a status). It is set alongside any status when `accuracyMeters > 100`. It never overrides the status.

---

## LocationSample

A single GPS reading sent by the sharer's device. Contains:
- `capturedAt` – client-reported time of the fix (reference only)
- `receivedAt` – server-clock timestamp when the API accepted the sample (authoritative)
- `accuracyMeters` – horizontal accuracy radius in metres as reported by the device OS

---

## FreshnessWindow

The 2-minute threshold that separates `FRESH` from `STALE` (Section 6.4). The adaptive update interval (F29) is designed to stay below 90 s so receivers always see `FRESH`.

---

## ACCURACY_LOW

A flag set when `accuracyMeters > 100`. Shown alongside the freshness status badge; it **never** overrides the freshness status and is not a separate freshness level.
