# Limits and Future Work

> Draft for W5-B2 (issue #66). Author: Văn Bảo. Sources: SRS Sections 13 and 16, the module note `docs/modules/chat-realtime.md` (Section 8) and open issues.
> Claims marked `<!-- VERIFY -->` must be re-checked against the final `main` before submission.

## 1. Approach

The report states what the system does **not** do as clearly as what it does. Section 13.1 of the SRS lists what is not promised to users; this chapter adds the technical limits found while building and testing, and the features that were cut.

## 2. Technical limits

| # | Limit | Consequence | Mitigation in place | Possible fix |
|---|---|---|---|---|
| L1 | **Single WebSocket instance.** Rooms live in the memory of one API process. | The API cannot scale out without losing hints. | The MVP runs one instance; REST stays the source of truth. | A shared bus (Redis pub/sub or PostgreSQL `LISTEN/NOTIFY`) behind the same `HintPublisher` port, sticky sessions, and eviction broadcast to every instance. |
| L2 | **Mid-handshake logout window.** A logout between the session check and the socket registration leaves that socket open. | It may receive id-only hints for up to the access-token lifetime. | Bounded by the expiry timer (at most 15 minutes); hints carry no content and every read is re-authorized. | Re-check the session after registration. |
| L3 | **No rate limiting yet** on login, register and invite claim (issue #124), nor on chat send. | Brute force and email enumeration are possible. | Argon2 password hashing; uniform error bodies. | Per-IP and per-email limits before a public deploy. <!-- VERIFY: #124 status --> |
| L4 | **No delivery guarantee for hints.** No FCM push. | A killed or offline app learns of changes only when it next opens. | Refetch on start, on resume and after every `ready`. | Optional FCM push (F19). |
| L5 | **Rooms fixed at connect.** | A family joined later is heard only after a reconnect. | The app reconnects on resume. <!-- VERIFY --> | Join rooms on the membership event. |
| L6 | **Background location is limited by the operating system.** | No promise of updates while the app is in the background or in Doze. | The MVP shares in the foreground only, with time-limited sessions that expire on the server. | See the OS-limits report and the pervasive computing chapter (Tuấn Anh, W5-T1, W5-T3). <!-- VERIFY: chapter title --> |
| L7 | **Revocation while the receiver is offline.** | The receiving device keeps its old cache until it reconnects. | The API blocks access at once; the cache is purged on reconnect (SRS Section 13). | — |
| L8 | **Approximate GPS.** | A wrong "arrived" signal is possible. | Accuracy shown; manual check-in with `UNVERIFIED` state. | — |

## 3. Features recorded as future work

The Definition of Done (SRS Section 16) requires that any feature without a working, tested proof of concept is recorded as future work and never claimed as done. On the date of this draft the list is: <!-- VERIFY against W5-N3 and the final Definition of Done -->

| Feature | Status | Note |
|---|---|---|
| F18 photo and location messages in chat | Not built <!-- VERIFY --> | The schema already has `type`, `attachment_path` and `location_snapshot` columns. |
| F15, F20, F23, F24 | Future work unless proven <!-- VERIFY --> | F24 (background sharing) depends on L6. |
| F25–F27 (stretch) | Not scheduled | Work plan, week 5 goal. |
| `audit_events`, avatar upload, refresh-token reuse detection | Future work <!-- VERIFY --> | Listed in W5-N3. |
| Push notifications (FCM) | Not built | See L4. |
| Polling fallback when WebSocket is blocked | Not built <!-- VERIFY --> | Needs no server code: the same REST refetch on a timer. |

## 4. Future work

In order of value for a real deployment:

1. **Rate limiting and abuse protection** (L3), required before any public release.
2. **Horizontal scaling of real-time hints** (L1) through a shared bus behind the existing port.
3. **Push notifications** (L4) so that a family member learns of a message without opening the app.
4. **Photo and location messages** (F18), reusing the private media storage built for Moments.
5. **Background sharing** (F24), after a study of foreground-service rules per Android version and Google Play policy.
6. **Legal and consent review** before any use with children (SRS Section 13.1).
