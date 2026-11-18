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
