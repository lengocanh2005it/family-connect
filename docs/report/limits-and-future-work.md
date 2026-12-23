# Limits and Future Work

> Draft for W5-B2 (issue #66). Author: Văn Bảo. Sources: SRS Sections 13 and 16, the module note `docs/modules/chat-realtime.md` (Section 8) and open issues.
> Status as of 1 Dec 2026, checked against the open pull requests and the issue tracker. *(not on `main` yet)* marks work that is not merged; the `PENDING` marker after it names its owner and issue. `<!-- PENDING: … -->` names the chapter or screen still missing and who owns it.

## 1. Approach

The report states what the system does **not** do as clearly as what it does. Section 13.1 of the SRS lists what is not promised to users; this chapter adds the technical limits found while building and testing, and the features that were cut.

## 2. Technical limits

| # | Limit | Consequence | Mitigation in place | Possible fix |
|---|---|---|---|---|
| L1 | **Single WebSocket instance.** Rooms live in the memory of one API process. | The API cannot scale out without losing hints. | The MVP runs one instance; REST stays the source of truth. | A shared bus (Redis pub/sub or PostgreSQL `LISTEN/NOTIFY`) behind the same `HintPublisher` port, sticky sessions, and eviction broadcast to every instance. |
| L2 | **Mid-handshake logout window.** A logout between the session check and the socket registration leaves that socket open. | It may receive id-only hints for up to the access-token lifetime. | Bounded by the expiry timer (at most 15 minutes); hints carry no content and every read is re-authorized. | Re-check the session after registration. |
| L3 | **No rate limiting yet** on login, register and invite claim (issue #124), nor on chat send. | Brute force and email enumeration are possible. | Argon2 password hashing; uniform error bodies. | Per-IP and per-email limits before a public deploy (#124, open on 1 Dec 2026). |
| L4 | **No delivery guarantee for hints.** No FCM push. | A killed or offline app learns of changes only when it next opens. | Refetch on start, on resume and after every `ready`. | Optional FCM push (F19). |
| L5 | **Family rooms fixed at connect.** | A family joined later is heard only after a reconnect. | A new conversation joins connected sockets at once (`ConversationRooms`, #142); the app closes the socket in the background and reconnects and refetches on every resume (`RealtimeLifecycle`, #137). | Join rooms on the membership event. |
| L6 | **Background location is limited by the operating system.** | No promise of updates while the app is in the background or in Doze. | The MVP shares in the foreground only (a new fix every 30 s while the app is open, *(not on `main` yet)* <!-- PENDING: repeated foreground location updates (Huy, #21) -->), with time-limited sessions that expire on the server. | See the OS-limits report and the pervasive computing chapter (Tuấn Anh, W5-T1, W5-T3). <!-- PENDING: chapter titles from Tuấn Anh's W5-T1 and W5-T3, not written yet --> |
| L7 | **Revocation while the receiver is offline.** | The receiving device keeps its old cache until it reconnects. | The API blocks access at once; the cache is purged on reconnect (SRS Section 13). In the Room cache *(not on `main` yet)* <!-- PENDING: Room offline cache (Huy, #38) --> a `404` on a family's members deletes that family's cached members, chats, messages and cursors, and sign-out clears every table. | — |
| L8 | **Approximate GPS.** | A wrong "arrived" signal is possible. | The server flags accuracy worse than 100 m (`accuracyLow`) without changing the freshness status. Check-in is manual (`MANUAL`) and `UNVERIFIED` unless the submitted fix is within 150 m of the place, accurate to 50 m and at most 2 minutes old; the client cannot set either field *(not on `main` yet)* <!-- PENDING: check-in API (Tuấn Anh, #45) -->. The Check-in screen sends the current fix only when location is already allowed and shows the server's labels *(not on `main` yet)* <!-- PENDING: places and check-in screens (Tuấn Anh, #44 #45) -->. | Automatic geofencing (F23) can add a `GEOFENCE` source. |
| L9 | **Revoked member's location share.** | A member whose membership becomes inactive keeps an active share until it expires, so the family can still see their last position. | Reads are refused at once for the revoked member; shares always expire on the server. Pinned as a known-gap `it.failing` test (#157). | Planned *(not on `main` yet)* <!-- PENDING: leave, transfer and remove member with revocation (Ngọc Anh, #30) -->: leave and remove member set the member's `ACTIVE` shares in that family to `STOPPED` and delete their recipient rows in the same transaction; an upload to the old share id then gets `410 SHARE_REVOKED`. The limit stays on `main` until that revocation work merges and #157's `it.failing` test becomes `it`. |
| L10 | **Updates only while the app is open.** | While a share is active and FamilyConnect is in the foreground, it sends a fresh fix every 30 s (back-off to 90 s on failures) *(not on `main` yet)* <!-- PENDING: repeated foreground location updates (Huy, #21); share recipients (Huy, #23) -->. In the background nothing is sent, so the marker turns `STALE` two minutes after the last upload. Without them a share sends one fix at start. | Freshness and age are always shown, so the receiver is never told "here now" for an old point. The Stop bar says "Updates only while FamilyConnect is open". | A location foreground service (F24), future work: a disabled skeleton was closed. <!-- PENDING: F24 background sharing stays future work (not scheduled; W5-N3, Ngọc Anh, records it in the Definition of Done) --> |

## 3. Features recorded as future work

The Definition of Done (SRS Section 16) requires that any feature without a working, tested proof of concept is recorded as future work and never claimed as done. On the date of this draft the list is (work plan Section 8, row 2, and W5-N3): <!-- PENDING: Ngọc Anh's W5-N3 updates the Definition of Done at the end of week 5; re-read this list against it -->

| Feature | Status | Note |
|---|---|---|
| F18 photo messages in chat | API built; Android send/show is *(not on `main` yet)* <!-- PENDING: chat photo messages, Android (Văn Bảo, #42) --> | The API stores a photo message and restricts downloads to the conversation's readers. The Android part needs a device check (pick, send, open on a second phone). |
| F18 location messages in chat | Built *(in review: #150 API, #162 Android display)* | The send button is *(not on `main` yet)* <!-- PENDING: location snapshot button in chat (Tuấn Anh, #42) -->: one fix, a text preview (coordinates, accuracy, time) and nothing sent until Send; a tapped card centers the family map on the point. The preview is text, not the small map the spec asks for. |
| F15, F20, F23, F24 | Not scheduled (work plan Section 8, row 2) | F24 (background sharing) depends on L6 and L10; the disabled foreground-service skeleton was closed. |
| F28 Context screen, F29 adaptive policy | F28 *(not on `main` yet)* <!-- PENDING: Context screen (Tuấn Anh, #48) -->; F29 not built | The Context screen reads real components (network, permission, Location setting, last fix, battery, own share and own latency only) and its "Copy log" holds no coordinates. Its interval row comes from `FixedUpdatePolicy` (always 30 s), the same policy the foreground update loop uses *(not on `main` yet)* <!-- PENDING: repeated foreground location updates (Huy, #21) -->; no adaptive policy exists. <!-- PENDING: F29 adaptive UpdatePolicy W3-T7 (Tuấn Anh), W3-H7 (Huy), research #98-#102, no PR --> |
| F25 battery level on the member card (stretch) | Built after the freeze (#397, 23 Dec 2026); device check open (#252) | Covered by unit and e2e tests. Not claimed as done until one phone shares and another shows the level. |
| F26 "Arrived" (stretch) | Partly built (#254) | The group message and its outbox entry are on `main` (#315); no screen uses them yet. |
| F27 quick status (stretch) | Built (#253) | API in #323, Android in #349. |
| `audit_events`, avatar upload, refresh-token reuse detection | Not scheduled (work plan Section 8, row 2) | Listed in W5-N3. |
| Push notifications (FCM) | Not built | See L4. |
| Polling fallback when WebSocket is blocked | Not built | Needs no server code: the same REST refetch on a timer. The app already refetches on start, on resume and after every `ready`. |

## 4. Future work

In order of value for a real deployment:

1. **Rate limiting and abuse protection** (L3), required before any public release.
2. **Horizontal scaling of real-time hints** (L1) through a shared bus behind the existing port.
3. **Push notifications** (L4) so that a family member learns of a message without opening the app.
4. **Finish photo messages** (F18; Tuấn Anh #32, Văn Bảo #42) and the location-snapshot button (Tuấn Anh, #42), and add the small map preview the spec asks for (W3-T5).
5. **Background sharing** (F24), after a study of foreground-service rules per Android version and Google Play policy.
6. **Legal and consent review** before any use with children (SRS Section 13.1).
