# Limits and Future Work

> Draft for W5-B2 (issue #66). Author: Văn Bảo. Sources: SRS Sections 13 and 16, the module notes `docs/modules/chat-realtime.md` (Section 8) and `docs/modules/location-moments.md` (Section 7), and open issues.
> Refreshed on 29 Dec 2026 against `v1.0.0-rc9` (`6ce32a69`). Every PR cited here is merged. "Device check open" means that no result on real phones is recorded.

## 1. Approach

The report states what the system does **not** do as clearly as what it does. Section 13.1 of the SRS lists what is not promised to users; this chapter adds the technical limits found while building and testing, and the features that were cut or are only partly built.

## 2. Technical limits

The numbers are the ones of the first draft. L2 and L9 were fixed since then and moved to Section 2.1.

| # | Limit | Consequence | Mitigation in place | Possible fix |
|---|---|---|---|---|
| L1 | **Single API instance.** WebSocket rooms and rate-limit counters live in the memory of one process. | The API cannot scale out without losing hints, and each instance would count attempts on its own. | The MVP runs one instance; REST stays the source of truth. | A shared bus (Redis pub/sub or PostgreSQL `LISTEN/NOTIFY`) behind the same `HintPublisher` port, sticky sessions, sign-out and eviction broadcast to every instance, and shared rate-limit counters. |
| L3 | **Rate limiting is not complete.** Token refresh and chat send have no limit. The API checks that `JWT_SECRET` is set, not that it is strong. | A signed-in client can flood a chat; a weak secret would go unnoticed. | Register, login, and invite creation, preview and claim are limited (#247, #309). Passwords use Argon2. | Limits on refresh and chat send, and a minimum secret length checked at start. |
| L4 | **No delivery guarantee for hints.** No FCM push. `location.updated` and `moment.created` are in the contract, but no module sends them yet. | A killed or offline app learns of changes only when it next opens. A new Moment reaches an open feed only when the user pulls to refresh or opens it again. | The open chat, inbox and map fetch again after every `ready`, and the app reconnects on every resume. The open map also refreshes every 15 s and the inbox badge every 30 s. | Send the two missing hints; optional FCM push (F19). |
| L5 | **Family rooms fixed at connect.** | A family joined later is heard only after a reconnect. | A conversation room is joined at its first hint, after an access check. The app opens a new socket right after it creates or joins a family, and reconnects and refetches on every resume. | Join rooms on the membership event. |
| L6 | **Background location is limited by the operating system.** | No promise of updates while the app is in the background or in Doze. | The release build shares in the foreground only, with time-limited sessions that expire on the server. | See F24 in Section 3, the OS-limits report and the pervasive computing chapter. |
| L7 | **Revocation while the receiver is offline.** | The receiving device keeps its old cache until it reconnects. | The API blocks access at once. When a family read answers `404`, the app deletes that family's cached data. | — |
| L8 | **Approximate GPS.** | A wrong "arrived" signal is possible. | The server flags accuracy worse than 100 m (`accuracyLow`) without changing the freshness status. Check-in is manual (`MANUAL`), and `UNVERIFIED` unless the submitted fix is accurate to 100 m and inside the radius of the Saved Place. The server decides this, not the client. | Automatic geofencing (F23). |
| L10 | **Updates only while the app is open** (release build). | In the background nothing is sent, so the marker turns `STALE` two minutes after the last upload. | Freshness and age are always shown, so the receiver is never told "here now" for an old point. The share screen says "Updates are sent only while Family Connect is open". | A location foreground service (F24), so far a proof of concept in debug builds. |
| L11 | **Adaptive sharing (F29) is evaluated on synthetic journeys only.** | Nothing is known yet about battery use or accuracy on real phones. In the simulation, a car that leaves during a pause is noticed up to 103 s later, and the P95 error of that journey is 205 m instead of 133 m. | The criteria were frozen before each evaluation run, and the failed first run is reported (`docs/srs/04-specs-location.md`). The marker still turns `STALE` when updates stop. | Measure on real devices (#102). |
| L12 | **A lost refresh response signs the user out.** | If the connection drops just after the server has replaced the refresh token, the app is signed out on that phone, and messages or posts still waiting to be sent are lost. | Rare: at most one refresh every 15 minutes. Everything already sent is on the server. | Accept a token that was replaced a few seconds ago once more; it weakens single use, so it needs its own security review. |
| L13 | **Measuring a route sends two positions to a third party.** "Measure distance from me" asks the public OSRM server (`router.project-osrm.org`) for the road route. | That server receives the coordinates of the person and of the member, without names. It is a public demo server without a promise of availability. | It happens only after a tap, and only for a member who is sharing with that person. Without an answer the app shows a straight line. | Run our own OSRM server, or calculate the route through our API, and name the service in the privacy text. |
| L14 | **Deletion requests are handled by hand.** Settings records the request on the server; nobody is notified and there is no admin page. | The data stays until an operator processes the request. | This was a deliberate cut for the course project (ADR 0008). A person can already stop all sharing at once and delete their own posts, messages and picture. | Deletion by the person in the app: confirm with the password, leave or transfer the family, delete the rows and the photo files. |

### 2.1. Limits of the first draft that are fixed

| # | Limit | Fix |
|---|---|---|
| L2 | A logout between the session check and the socket registration left that socket open. | The gateway checks the session again after it registers the socket, and closes the sockets of a signed-out session with `4001` (#322). |
| L9 | A removed member kept an active share until it expired. | Leaving or being removed stops the member's shares in that family in the same transaction, and removes the member from the recipients of other shares (#289). An upload to the old share gets `404` and stores nothing (test in `location-sharing.e2e-spec.ts`). |

## 3. Features not finished or not claimed as done

The Definition of Done (SRS Section 16) requires that any feature without a working, tested proof of concept is recorded as future work and never claimed as done. This table lists those features, and the ones that are built but still have an open part.

| Feature | Status | What is open |
|---|---|---|
| F15 albums and filters | Built in the app (#350) | Filters by month, poster and place work on the Moments loaded so far; the API has no album query. |
| F18 photo messages in chat | Built (#354, #355) | Device check open. |
| F18 location messages in chat | Built (#275, #331) | The location is sent as soon as a fix is found; the map preview before sending that the spec asks for is not built. Tapping the card opens a map at the sent point. |
| F20 Help message to the family | Built (#320, #328, #362) | Checked end to end on an emulator (#256); device check open. It does not replace emergency services, and the app says that instant delivery is not guaranteed. |
| F23 geofencing | Not built | #258 was closed as not planned; manual check-in covers the need. |
| F24 background sharing | Proof of concept, debug builds only (#359) | The release build has no such service. Doze, battery saver, force-stop, reboot and permission revocation are not verified (#259). |
| F28 Context screen, F29 adaptive sharing | Built (#299, #298, #387, #393, #394) | The comparison on real devices (#102). See L11. |
| F25 battery level on the member card (stretch) | Built after the freeze (#397, 23 Dec 2026) | Covered by unit and e2e tests. Not claimed as done until one phone shares and another shows the level (device run, #61). |
| F26 "Arrived" (stretch) | Built (#315, #405) | Covered by unit tests; no device run is recorded yet (#61). |
| F27 quick status (stretch) | Built (#323, #349) | — |
| F30 app language | Built (#402, #411) | The owner tried it on a real phone. Not every screen was checked in both languages, and TalkBack was not tested. |
| Profile picture (part of F01) | Built (#414, #415) | Checked against the production server and on an emulator; device check open. Pictures are not kept for offline use, so the initials are shown until the app has loaded them. |
| `audit_events`, refresh-token reuse detection | Not built | Recorded as future work in the Definition of Done (SRS Section 16). |
| Push notifications (FCM) | Not built | See L4. |
| Polling fallback when WebSocket is blocked | Partly built | The open map and the inbox badge refresh on a timer. The chat, the inbox list and the feed do not; this needs no server code. |
| F21 cursor sync in the app | API built (#285, #317, #327) | The app does not call the `.../changes` routes yet; it fetches the newest page again (see the chat chapter, Section 4.5). |

## 4. Future work

In order of value for a real deployment:

1. **Finish abuse protection** (L3), and close the two privacy gaps (L13, L14), before any public release.
2. **Real-device evidence** for adaptive sharing (L11) and for the features above whose device check is open.
3. **Horizontal scaling** (L1) through a shared bus behind the existing port.
4. **Push notifications** (L4) so that a family member learns of a message without opening the app.
5. **Close the gaps in built features:** the map preview before a location is sent in chat (F18) and an album query in the API (F15).
6. **Background sharing** (F24), after real-device evidence and a study of foreground-service rules per Android version and Google Play policy.
7. **Legal and consent review** before any use with children (SRS Section 13.1).
8. **New features:** shared tasks with reminders, then a family calendar (#418). Both need their own specification and privacy review, and useful reminders need push notifications first.
