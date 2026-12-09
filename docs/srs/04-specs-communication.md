# 04. Functional Specifications: Communication, Offline and Privacy (F16–F22)

> Part of the functional specs. See also: [account & family](04-specs-account-family.md) · [location](04-specs-location.md) · [moments](04-specs-moments.md)

## F16 — Family Group Chat (P0)

**Purpose:** one shared chat room per family.

**Main flow:** (1) Open Chat; (2) read the latest messages; (3) send text; (4) create the message on the server and emit a WebSocket hint; (5) devices fetch and display it; (6) paginate the history.

**Exceptions:** connection lost, duplicate send, the sender removed from the family, messages arriving out of order.

**Done when:** a message has a server ID, a server timestamp and a client-generated idempotency key; no chat room outside the family can be read.

## F17 — Direct Messaging (P1)

**Purpose:** private conversation between two members of the same group.

**Main flow:** (1) Choose a member; (2) open or create the two-party conversation; (3) send/receive text; (4) view the history.

**Exceptions:** both devices create the conversation at once, one person leaves the family, duplicate send request.

**Done when:** a pair of users in the same family has exactly one active conversation under the agreed rule; participants are verified on the server.

## F18 — Send Photo / Location in Chat (P1)

**Purpose:** exchange photos and locations through an explicit action.

**Main flow:** (1) The user taps attachment; (2) choose a photo or Share Current Location; (3) for a location, ask for permission if needed and preview the map; (4) send a payload with a coordinate/time snapshot; (5) the recipient taps to open the map.

**Exceptions:** no GPS fix, attachment too large, the location snapshot is already old, the user cancels.

**Done when:** a location sent in a message is a **snapshot** and never turns into live tracking; only the permitted recipients can read the attachment.

## F19 — In-app Notifications / Activity Inbox (P1)

**Purpose:** aggregate events: invites, comments, mentions, check-ins and new messages.

**Main flow:** (1) The backend writes a notification event; (2) the Inbox UI updates while online; (3) the user marks items as read; (4) navigate to the related object.

**Exceptions:** duplicate event, app closed, a notification arriving after the post was deleted.

**Done when:** group chat messages are collapsed into one inbox row per conversation (for example "5 new messages") that updates in place and is marked read when the chat is opened; the Inbox can be re-read from the database; **push is not promised once the app has been killed** unless FCM is integrated.

## F20 — Manual Help / SOS Message (P2)

**Purpose:** send a request-for-help message to the family; it does not replace emergency services.

**Main flow:** (1) Tap Help; (2) confirm to avoid accidental taps; (3) enter a message; (4) choose whether to attach a location; (5) the server stores it and emits an event.

**Exceptions:** network lost, no GPS, no member online, duplicate send.

**Done when:** the UI states clearly that *instant delivery is not guaranteed* and shows the sent/received status; it is never described as a rescue device.

## F21 — Offline Cache, Drafts & Retry (P0)

**Purpose:** the app stays useful on a weak connection.

**Main flow:** Room keeps minimal family metadata, the feed/chat that was loaded and is allowed to be cached, and drafts; the Outbox holds suitable text messages/posts; WorkManager retries after reconnecting; every action always has a state of `QUEUED/SENDING/SENT/FAILED`.

**Exceptions:** expired token, a member kicked while offline, the photo file is no longer on the device, duplicate send.

**Done when:** private data is not re-sent after logout/revoke; retries are idempotent; cached sensitive data is cleared according to membership changes once online. While offline, delivery of a revoke to the receiving device cannot be guaranteed.

## F22 — Family Privacy & Content Visibility Controls (P0)

**Purpose:** make viewing and location permissions easy to understand and change.

**Main flow:** (1) Choose the audience by group or by a list of members; (2) turn sharing on/off; (3) see who has access; (4) change permissions, leave the group, delete a moment, request data deletion; (5) the server updates the policy and the API checks permission on read.

**Exceptions:** user kicked, permissions changed while offline, a cached marker on the receiving device, data already captured in a screenshot.

**Done when:** permissions are enforced server-side; no new location is granted after a revoke; the UI never promises to withdraw data that others have already seen or captured.

A Data Deletion Request covers the requesting Profile and its associated personal data. Submitting the request stores it for manual processing, and the UI explains this handling. When the requester is a Family Owner, the person processing the request must resolve ownership through transfer or Family dissolution before executing deletion.

### Settings and Privacy decisions for issue #49

- The privacy overview lists active ShareSessions and the current Family Members permitted to view each session. A viewer with access through several sessions appears once in the combined viewer list.
- Cached privacy data shows its last update time. While offline or after a refresh failure, the UI marks the current permissions as unverified. With no cached overview, it shows that a connection is required to check access.
- Each confirmed Stop All Sharing action has a Profile-scoped command ID. The server atomically revokes all sessions existing when it first executes the command and records the result. A retry returns the original result. Explicit sharing started after that execution has its own lifetime. See [ADR 0008](../adr/0008-profile-wide-location-sharing-controls.md).
- Stop All Sharing and Sign Out stops local capture and uploads immediately, persists the pending command, and waits for server confirmation before invoking sign-out. A failure offers retry or an explicit Sign Out Only action explaining that server-side shares may remain active.
- Each Profile has at most one pending Data Deletion Request. Concurrent submissions and retries return the same pending request. Settings shows its receipt date and pending manual-processing status. If the request has been resolved and the Profile still exists, the Profile may submit a new request.
- A Family-wide Audience includes active Family Members who join after the ShareSession starts. A selected-recipient audience remains limited to its recorded recipients who remain active members. A leaving or removed member loses access immediately. The privacy viewer list is deduplicated across sessions.
- While a Stop All Sharing command is pending, the device stops local capture and does not start a new share. The pending command survives restart and retries with the same command ID until confirmed or the user explicitly chooses Sign Out Only.
- Data Deletion Request submission requires explicit confirmation of the Profile and associated personal data and explains manual processing. The app reports receipt only after a server response. Offline or failed submissions remain unconfirmed and retryable.
- Location revoke routes remain callable by supported authenticated clients when the minimum app version guard would reject ordinary business routes. Ownership, membership and validation checks remain mandatory. The Settings leave flow follows Family management: a Member confirms leaving, while an Owner transfers ownership or dissolves the Family first.

### Privacy API contract

- `GET /me/privacy` returns the caller's active ShareSessions, audience rules, current viewer IDs and display names, and `updatedAt`. It omits emails, coordinates, view history and other Families.
- `POST /me/sharing/stop-all` accepts a client-generated command ID and returns `204` for the first execution and valid retries, including when there are no active sessions.
- `POST /me/deletion-requests` accepts a client-generated request ID scoped to the Profile and returns the existing request on a retry. The MVP payload has no mutable request content, so it does not add a content-conflict branch.
- All three routes require an active Auth Session and derive the Profile from the JWT. Deletion confirmation warns that data already seen, downloaded or captured by others may not be recoverable.

### Request lifecycle and retention

- Data Deletion Requests use `PENDING` and `RESOLVED`. Submission accepts `requestId` as a UUID. Manual processing records resolution. The app offers submission and receipt status. The Profile may continue using the app while the request is pending.
- Concurrent submissions with distinct IDs return the same pending request. A retry of a resolved request ID returns that original request. A fresh request ID may create a new pending request once the previous request is resolved.
- Stop All Sharing command records and Data Deletion Request records remain for the lifetime of their Profile. The manual deletion process handles their removal with the associated Profile data.
- Revocation immediately prevents location reads from returning the revoked session's samples. Existing sample retention governs stored samples. A successful stop operation completes independently of sample cleanup.
- Viewer names are read from the current Profile display names. Access records reference Profile IDs. The overview lists current authorized viewers, excludes the sharing Profile itself, and reflects a name change on the next refresh.
- The pending-request UI explains manual processing and that already viewed, downloaded or captured information may remain with its recipients. Request resolution is handled manually.

### Settings integration and verification

Settings supports editing the display name through `PATCH /me`, reviewing location access, Stop All Sharing, leaving the Family through issue #30's Owner and Member flows, requesting data deletion, and ending the current Auth Session. The combined Stop All Sharing and Sign Out action waits for revocation confirmation before invoking the existing logout flow.

Verification covers multiple sessions and devices, dynamic Family audiences, selected recipients, changed names, membership revocation, expired sessions, stale cache, restart with a pending command, failed stop confirmation, and concurrent create versus stop operations. Retry tests cover a later share surviving an old stop command and a resolved deletion request being returned for its original request ID. Concurrent deletion submissions must produce one pending request.

Security tests verify Profile isolation, expired or revoked Auth Sessions, Family-scoped access, and the version exemption for revoke operations. Each applicable outsider or revocation test must fail when its authorization rule is deliberately removed. Revocation and idempotency code require a second person's line-by-line review under AGENTS.md. Android ViewModel logic uses fake repositories and Turbine tests.
