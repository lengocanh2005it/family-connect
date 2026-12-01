# 14. Demo Script for the Instructor

**Setting:** a family with A and B, using two Android phones.

1. **Onboarding:** A creates a FamilyConnect family and generates a QR code; B scans it (or opens the invite link) and joins.
2. **Location:** A taps Share Location for 30 minutes and the app asks for permission; B sees A's marker with the time and accuracy.
3. **Context:** A moves a short distance (or simulates GPS with the Android Emulator in a clearly labeled technical demo); B sees the location update while A's sharing mode is on. When A stops moving, the Context screen shows the update interval growing.
4. **Control:** A taps Stop Sharing; B refreshes and can no longer query the shared location.
5. **Check-in:** A picks the school and checks in manually; B sees the new event in the timeline.
6. **Moments:** A picks a photo, attaches a place and a caption; B reacts and comments.
7. **Chat:** B writes in the family chat; A replies and sends a location snapshot.
8. **Failure:** Turn off A's network and show the Context screen reacting; compose a message into the outbox; B sees the age of the old location instead of "is here now"; turn the network back on and the sync creates no duplicate.
9. **Permission:** Revoke A's GPS; the app does not crash and chat/feed keep running.
10. **Security:** Use an account from another group to try to read a private moment/location; the API rejects it.

**Demo conclusion:** it shows an application that adapts to the user's context and environmental conditions; the team does not need to dig deep into the Android OS.

---

# 15. Defense Questions and Answers

Each answer is short enough to say aloud (four sentences at most). **Answer** names who answers first: **Bảo** (Văn Bảo: chat, real-time, test harness), **Ngọc Anh** (auth, family, invites), **Tuấn Anh** (location, media, pervasive computing), **Huy** (Android, map, offline). **Source** points to the code or document behind the answer; code paths are under `api/`. In the rehearsal (W5-B6), each member also answers questions about a module they did not write.

Status on 1 Dec 2026: *(in review: #N)* is a status note: the source is in an open pull request whose CI is green, and all of Văn Bảo's open PRs also passed together on an integration branch. It does not mean the answer is uncertain. *(not on `main` yet)* means the answer describes work that is not merged; the `PENDING` marker after it names the owner and issue; say "not merged yet" if asked before then. `<!-- PENDING: … -->` names the Android screen, device run or other member's review an answer still waits for, and who owns it; say so honestly if asked before it lands. The rehearsal plan for W5-B6 is in [`docs/defense/rehearsal-plan.md`](../defense/rehearsal-plan.md).

Earlier numbering of this section (used in the slide notes of #148): Q1 → L1, Q2 → L2, Q3 → L6, Q4 → A2, Q5 → O1, Q6 → S1, Q7 → L4, Q8 → A3.

## 15.1. Architecture

**A1. How is the backend organised, and how do you stop the layers from mixing?** — Answer: Bảo
Each module has four layers (`domain`, `application`, `infrastructure`, `presentation`), and dependencies point inward only. `eslint-plugin-boundaries` fails the build on a wrong-way import, and a module calls another module only through an application port, never its infrastructure. Controllers call exactly one use case, and authorization lives in the use case, so REST and WebSocket share one checking path.
*Source:* `docs/srs/06-technical-architecture.md` (6.6); `api/eslint.config.mjs`; `AGENTS.md` (Correctness).

**A2. How do you prove this is Pervasive Computing and not just a social network?** — Answer: Tuấn Anh
The product reacts to the context of location, time, accuracy, connectivity and permissions. The UI and the business flow change by themselves: stale markers, permission fallback, manual check-in, offline outbox, sharing-session expiry and multi-device context propagation.
*Source:* `docs/srs/09-pervasive-computing.md`; former Q4.

**A3. Why not use AI?** — Answer: Tuấn Anh
The core of the problem lies in mobile context, synchronization, privacy and user interaction. The core functions need neither an AI model nor a training dataset; they rely on mobile APIs, rules and state machines, and backend security.
*Source:* former Q8.

**A4. Why one server with in-memory WebSocket rooms, and no Redis?** — Answer: Bảo
The MVP runs one API instance on one VPS, so an in-memory `RealtimeHub` is enough and has fewer moving parts. It sits behind the `HintPublisher` port, so a shared bus (Redis pub/sub or PostgreSQL `LISTEN/NOTIFY`) can replace it without touching the modules that publish. Scaling out would also need sticky sessions and eviction broadcast to every instance.
*Source:* `docs/srs/06-technical-architecture.md` (6.5: "No Redis, queues or Kubernetes in the MVP"); `docs/modules/chat-realtime.md` (7, 8) *(in review: #138, #126)*.

**A5. How do the Android app and the API stay compatible?** — Answer: Bảo
Swagger (OpenAPI) is the contract, and the Kotlin DTOs must match it. On every pull request, CI exports the OpenAPI document of the branch and of its base and runs `oasdiff breaking`; a deliberate break needs a new `/v2` route or the `breaking-change-approved` label. The WebSocket contract cannot be written in OpenAPI, so it is a separate document, and clients ignore unknown events and fields. A build below `MIN_SUPPORTED_APP_VERSION` gets `426 APP_UPDATE_REQUIRED`, and the app then shows a blocking "Update required" screen with the minimum version, from which "View saved data" returns to the cached screens under a banner *(not on `main` yet)* <!-- PENDING: update-required screen (Ngọc Anh, #54) -->.
*Source:* `docs/srs/06-api-versioning.md`; `docs/modules/chat-realtime.md` (6.5) *(in review: #118, #120)*; `api/test/app-version.e2e-spec.ts`; `AppUpdateInterceptorTest`, `AppUpdateViewModelTest` *(not on `main` yet)* <!-- PENDING: update-required screen (Ngọc Anh, #54) -->.

## 15.2. Security and authorization

**S1. How do you keep people outside the family from seeing photos and locations?** — Answer: Ngọc Anh
The server checks the JWT, the Auth Session and the membership inside the use case of every endpoint; `JwtAuthGuard` only authenticates. For locations, the repository returns only shares that are family-visible or name the caller as a recipient, so Android never receives everything to filter in the UI. Photos are re-encoded on upload so EXIF and GPS are dropped, stored under a random name on a private volume with no public URL, and `GET /v1/media/{id}` streams one only to an active member of its family who may also read what it is attached to (the moment, or the chat conversation), with the same `404` for everyone else *(not on `main` yet)* <!-- PENDING: private photo storage (Tuấn Anh, #32); post a moment (Tuấn Anh, #33); chat photo messages, API (Văn Bảo, #42) -->.
*Source:* `docs/srs/06-technical-architecture.md` (6.2, 6.6); `docs/srs/04-specs-moments.md` (no public URL); `api/src/modules/location/application/get-family-locations.use-case.ts`; `api/src/modules/media/` and `api/test/media.e2e-spec.ts` *(not on `main` yet)* <!-- PENDING: private photo storage (Tuấn Anh, #32) -->; `api/test/chat-photo.e2e-spec.ts` *(not on `main` yet)* <!-- PENDING: chat photo messages, API (Văn Bảo, #42) -->; former Q6.

**S2. A user from another family guesses an id. What does the API return, and why not `403`?** — Answer: Ngọc Anh
`404 NOT_FOUND`, with the same body as for an id that does not exist, so an attacker cannot probe which ids exist. `FamilyAccessPolicy` turns an empty membership-scoped query into `NotFoundError`, and the membership filter is inside the query itself, so there is no gap between loading and checking. Only an active member of that family can get `403` (for example a `MEMBER` creating an invite), because a member already knows the family exists.
*Source:* `api/src/modules/family/application/family-access.policy.ts`; `api/test/family.e2e-spec.ts`; `docs/defense/auth-invite-revocation-questions.md` (Q5) *(in review: #113)*; `docs/modules/chat-realtime.md` (Q4) *(in review: #138)*.

**S3. How do you know your security tests actually test something?** — Answer: Bảo
Each outsider test has a control: an active member must not get `404`, so a wrong URL cannot make the outsider test pass by accident. The author of each PR removed the check once and saw the test go red, and the reviewer repeats this. The route-coverage suite reads every route the server actually mounts, so a new route missing from the security table fails CI; the notifications integration work adds all 11 moments, comments and reactions routes and the invite-revoke route, each with a member control and a guessed id *(not on `main` yet)* <!-- PENDING: notifications wiring for invite, moments and check-in (Văn Bảo, #43) -->. `expectOutsider404` compares the body as well as the status, and has its own test that feeds it a leaking response.
*Source:* `AGENTS.md` (Security); `docs/modules/chat-realtime.md` (6.2, 6.3, Q5) *(in review: #111, #114, #138)*.

**S4. What is the weakest point of `FamilyAccessPolicy`?** — Answer: Ngọc Anh
`requireAccessible` trusts the caller to pass a query that already applies the membership filter; nothing in the type system enforces it. A new use case with an unscoped query would compile and pass unit tests that use a fake. The mitigations are the route-wide outsider suite, the authorization review (W4-N2), and reviewers checking every new `requireAccessible` call.
*Source:* `docs/defense/auth-invite-revocation-questions.md` (finding F6) *(in review: #113)*.

**S5. What if the Owner loses ownership at the same moment they create an invite?** — Answer: Ngọc Anh
The use case reads the caller's role under a row lock in the same transaction as the invite insert. A concurrent transaction that deactivates the Owner either waits for the invite to commit, or, if it committed first, the role read finds nothing and the request gets `404`. An e2e test holds an uncommitted deactivation, waits until the invite request blocks, commits, and expects `404`.
*Source:* `api/src/modules/family/infrastructure/prisma-family.repository.ts`; `api/test/family.e2e-spec.ts`; `docs/defense/auth-invite-revocation-questions.md` (Q6) *(in review: #113)*.

## 15.3. Auth and sessions

**U1. How do refresh tokens work, and what stops two parallel refreshes from both succeeding?** — Answer: Ngọc Anh
The refresh token is 32 random bytes, and only its SHA-256 hash is stored, so a database leak gives no usable token. Rotation runs in one transaction that locks the Auth Session row, re-reads the token, and refuses it if it is already rotated, ended or expired. Two concurrent refreshes queue on that lock: one gets `200`, the other `401`, and an e2e test asserts exactly that.
*Source:* `api/src/modules/auth/infrastructure/prisma-auth.repository.ts`; `api/test/auth.e2e-spec.ts`; `docs/defense/auth-invite-revocation-questions.md` (Q1) *(in review: #113)*.

**U2. After logout the access JWT still has up to 15 minutes left. Can it still read family data?** — Answer: Ngọc Anh
No. Every HTTP request and every WebSocket handshake checks that the Auth Session (`sid` in the JWT) is still active, not only the signature. Logout sets `ended_at` on the session, so the next request returns `401`; the algorithm is pinned to HS256, so `alg: none` is rejected.
*Source:* `api/src/modules/auth/application/auth.use-cases.ts`; `api/src/modules/auth/infrastructure/jwt-access-token.codec.ts`; `docs/adr/0004-end-auth-session-on-logout.md`; `docs/defense/auth-invite-revocation-questions.md` (Q2) *(in review: #113)*.

**U3. How are passwords stored, and can an attacker tell whether an email is registered?** — Answer: Ngọc Anh
Argon2id with 19 MiB memory, 2 iterations and parallelism 1, the first OWASP setting. Login runs Argon2 against a dummy hash for an unknown email and returns the same `401` as for a wrong password, so login does not leak which emails exist. Register does: a duplicate email returns `409 EMAIL_ALREADY_EXISTS`, a product choice from the spec so the app can show a clear message, and without rate limiting (X1) this allows enumeration.
*Source:* `api/src/modules/auth/infrastructure/argon2-password-hasher.ts`; `docs/srs/07-database-design.md`; `docs/defense/auth-invite-revocation-questions.md` (Q3) *(in review: #113)*.

**U4. Someone steals a refresh token and uses it first. What happens?** — Answer: Ngọc Anh
The real user's next refresh fails with `401`, but the attacker's new token stays valid until that session is logged out or its 30 days end. We do not end the session when a rotated token is replayed, so that a lost response or a duplicate request cannot sign the user out (ADR 0004). This is an accepted medium risk; a middle ground is to end the session only when the replay comes more than a few seconds after rotation.
*Source:* `docs/adr/0004-end-auth-session-on-logout.md`; `docs/defense/auth-invite-revocation-questions.md` (finding F1) *(in review: #113)*.

**U5. How is a Family Invite token generated, stored and limited?** — Answer: Ngọc Anh
It is 80 random bits written as 16 Crockford Base32 characters, and only its SHA-256 hash is stored; the raw token appears only in the `201` response. It lives 900 seconds by default (60–3600 allowed), with the expiry taken from the server clock. Guessing a live token takes about 2^79 tries. `POST /v1/invites/claim` looks the hash up under a row lock (`FOR UPDATE`) in one transaction, so five users racing one code give one `201` and four `410`; an unknown, expired, used or revoked code gets the same `410 INVITE_UNAVAILABLE`, an existing member's replay gets `200` with no second membership, and the Owner can revoke an unused invite with `DELETE /v1/families/{id}/invites/{inviteId}` *(not on `main` yet)* <!-- PENDING: invite claim (Ngọc Anh, #19); invite revoke (Ngọc Anh, #19) -->.
*Source:* `api/src/modules/family/application/create-family-invite.use-case.ts`; `api/src/modules/family/application/claim-family-invite.use-case.ts` and `api/test/invite-claim.e2e-spec.ts` *(not on `main` yet)* <!-- PENDING: invite claim (Ngọc Anh, #19); invite revoke (Ngọc Anh, #19) -->; `docs/defense/auth-invite-revocation-questions.md` (Q4) *(in review: #113)*.

**U6. What is inside the QR code, and can a malicious QR make the app do something?** — Answer: Ngọc Anh
The QR holds `https://<host>/join#<code>`: the host of the configured API, and the 16-character token in the fragment, which browsers never send to a server, so it stays out of server logs. The scanner accepts only that exact shape on that host; any other host, a port, `http`, another path, a query or a malformed token is rejected on the phone with nothing sent to the server. Scanning uses the Google code scanner from Play services, so the app needs no camera permission, and a valid scan goes through the same claim as a typed code *(not on `main` yet)* <!-- PENDING: QR invite and scan (Ngọc Anh, #19) -->. Opened with the system camera, the link shows a `/join` page whose inline script reads the fragment and makes no request (CSP `default-src 'none'`), or, as a verified App Link, opens the Join screen with the code only prefilled: nothing is claimed until the user taps Join *(not on `main` yet)* <!-- PENDING: invite landing page and assetlinks.json (Ngọc Anh, #19); invite App Link (Ngọc Anh, #19) -->.
*Source:* `app/.../model/InviteQrPayload.kt`, `JoinFamilyViewModelTest` (18 foreign payloads rejected), `InviteViewModelTest` *(not on `main` yet)* <!-- PENDING: QR invite and scan (Ngọc Anh, #19) -->; `api/test/invite-link.e2e-spec.ts` *(not on `main` yet)* <!-- PENDING: invite landing page and assetlinks.json (Ngọc Anh, #19) -->; `InviteLinkTest` *(not on `main` yet)* <!-- PENDING: invite App Link (Ngọc Anh, #19) -->; `docs/srs/10-work-plan.md` (W2-N3, W3-N6).

## 15.4. Chat and real-time

**C1. Two phones send the same message at the same time because of a retry. Why is there only one row?** — Answer: Bảo
The client reuses one `clientMessageId` per message, and `messages` has `UNIQUE(sender_id, client_message_id)`. The repository runs `INSERT … ON CONFLICT DO NOTHING` and then reads by that key, so the loser reads the winner's row and both requests return the same server id. An e2e test fires identical requests in parallel and counts one row; reusing the key with another body returns `409`.
*Source:* `docs/modules/chat-realtime.md` (4.1, Q1) *(in review: #122, #138)*.

**C2. Why does the WebSocket send only ids instead of the message itself?** — Answer: Bảo
So there is one read path with one authorization check: every read goes through REST, which checks active membership on every request. A lost, duplicated or late hint is then harmless, because the client refetches. `toWireHint` enforces this in code: it copies only the listed fields, and each must be a UUID. New moments follow the same rule: `moment.created` carries ids only, goes to the family room after a real insert, and never reaches an outsider's socket *(not on `main` yet)* <!-- PENDING: notifications wiring for invite, moments and check-in (Văn Bảo, #43) -->.
*Source:* `docs/adr/0003-websocket-hints-on-fastify-esm.md`; `docs/modules/chat-realtime.md` (Q2) *(in review: #126, #138)*.

**C3. A member is removed, or logs out, while their socket is open. What can they still see?** — Answer: Bảo
Nothing new: their next REST call returns `404`. Removal stops their shares and sets `left_at` on their conversations in the same transaction, then, after commit, evicts all their sockets from that family's room and its conversation rooms and remembers the eviction, so a socket still loading its rooms cannot rejoin *(not on `main` yet)* <!-- PENDING: leave, transfer and remove member with revocation (Ngọc Anh, #30) -->. Logout closes that session's sockets with `4001`, and every socket closes when its access token expires (at most 15 minutes); the known gap is a logout during the handshake itself, also bounded by token expiry.
*Source:* `docs/modules/chat-realtime.md` (4.4, 8, Q3) *(in review: #126, #128, #142, #138)*; `api/test/family-membership.e2e-spec.ts` T10 *(not on `main` yet)* <!-- PENDING: leave, transfer and remove member with revocation (Ngọc Anh, #30) -->; `docs/defense/auth-invite-revocation-questions.md` (finding F4) *(in review: #113)*.

**C4. What does a phone miss when the app is offline or killed?** — Answer: Bảo
Hints are not delivered, and there is no push when the app is killed (FCM is optional and not built). The app keeps the socket open only in the foreground, and each time it is signed in and comes back to the foreground it reconnects and refetches; the open chat then catches up through `messages/changes` from its sync cursor. If a network blocks WebSocket, the fallback is the same refetch on a timer, with no extra server code (not built).
*Source:* `docs/srs/06-technical-architecture.md` (6.2); `app/.../core/realtime/RealtimeLifecycle.kt` *(in review: #137)*; `app/.../ui/chat/thread/ChatThreadViewModel.kt` *(in review: #143, #151)*; `docs/modules/chat-realtime.md` (4.3, 8) *(in review: #138)*.

**C5. Your sync cursor carries a timestamp. Why can't a client edit it to read more?** — Answer: Bảo
It is signed with an HMAC derived from `JWT_SECRET` and bound to one stream, so an edited cursor or one used on another stream gets `400 SYNC_CURSOR_INVALID` and the client resyncs from a snapshot. It also grants nothing: every `.../changes` route checks active membership before it decodes the cursor, so an outsider or a removed member gets `404` whatever cursor it sends.
*Source:* `api/src/shared/sync-cursor.ts`; `docs/contracts/sync.md` *(in review: #144)*; `api/test/sync-messages.e2e-spec.ts` *(in review: #146)*.

**C6. How can sync miss a message, and how did you prevent it?** — Answer: Bảo
A row is sent when its `updated_at` is after the client's cursor. Rows used to be stamped by the API server's clock while cursors were measured on the database clock, so on a server running behind the database a new message could be stamped before a cursor already sent, and that phone never got it. Database triggers now stamp every insert and update with `clock_timestamp()`, the last cursor stays 5 seconds behind, and an integration test sends a wrong timestamp on purpose to prove the database wins.
*Source:* `api/prisma/migrations/20261201_sync_updated_at/migration.sql`, `20261201_notification_sync/migration.sql`; `api/test/sync-updated-at.integration-spec.ts` *(in review: #144, #149)*; `docs/modules/chat-realtime.md` (9.1) *(in review: #138)*.

**C7. How is a location sent in chat different from live location sharing?** — Answer: Bảo
A chat location is a snapshot: one point with accuracy and capture time, validated like a location sample (ranges, capture time at most 5 minutes ahead of the server). The repository has no update method, so it can never move, and resending other coordinates under the same `clientMessageId` returns `409`. It creates no share and starts no tracking (T09); hints and inbox rows carry ids only, never coordinates.
*Source:* `api/src/modules/chat/domain/message-content.ts`; `api/test/chat-message-types.e2e-spec.ts` "never changes a stored snapshot and never starts live tracking (T09)" *(in review: #150)*.

## 15.5. Location and privacy

**L1. If a member uninstalls the app, how do you locate them?** — Answer: Tuấn Anh
We cannot: the data source is gone. The system does not pretend to know where that person is; it shows only what was updated earlier, if still permitted, with a stale state, and the sharing session expires on the server. FamilyConnect is not parental surveillance.
*Source:* `docs/srs/13-risks-and-limits.md` (13.1); former Q1.

**L2. Does GPS keep running when the app is closed?** — Answer: Tuấn Anh
The MVP does not promise that. We share in the foreground or on a manual action, to keep permission control and a product we can demonstrate; while a share is active and the app is in the foreground, it sends a fresh fix every 30 s, backing off to 90 s on failures, and sends nothing once the app leaves the screen; the Stop bar says "Updates only while FamilyConnect is open" *(not on `main` yet)* <!-- PENDING: repeated foreground location updates (Huy, #21) -->. Background sharing (F24) needs research on location permissions, foreground services and the limits of each Android version, so it is future work.
*Source:* `docs/srs/06-technical-architecture.md` (6.3); `docs/srs/13-risks-and-limits.md` (13.1); `core/location/ShareUpdateLoop.kt`, `ShareUpdateLoopTest` *(not on `main` yet)* <!-- PENDING: repeated foreground location updates (Huy, #21) -->; former Q2.

**L3. How does the app decide that a location is live or stale?** — Answer: Tuấn Anh
The server decides from its own `received_at`, never from the phone's clock: `FRESH` up to 2 minutes, `STALE` after that, `UNKNOWN` with no sample or a capture time more than 5 minutes in the future, and `SHARING_OFF` once the share is expired or revoked. Accuracy worse than 100 m adds an `accuracyLow` flag but never changes the status.
*Source:* `api/src/modules/location/domain/location-freshness.ts`; `docs/srs/06-technical-architecture.md` (6.4).

**L4. What if GPS error makes an "arrived" notification wrong?** — Answer: Tuấn Anh
The MVP uses manual check-in with source `MANUAL`, marked `VERIFIED` only when the submitted fix is within 150 m of the place, accurate to 50 m or better and at most 2 minutes old, otherwise `UNVERIFIED`; the request has no field for either, so the client cannot set them *(not on `main` yet)* <!-- PENDING: check-in API (Tuấn Anh, #45) -->. Accuracy is shown clearly: the server flags accuracy worse than 100 m (`accuracyLow`) and never turns it into "arrived". Automatic geofencing is an advanced proof of concept and is never promised to be accurate. The Check-in screen sends the current fix only if location is already allowed, never asks for it, and shows the server's `MANUAL` and `VERIFIED`/`UNVERIFIED` labels *(not on `main` yet)* <!-- PENDING: places and check-in screens (Tuấn Anh, #44 #45) -->.
*Source:* `api/src/modules/places/domain/checkin-verification.ts`, `api/test/checkins.e2e-spec.ts` *(not on `main` yet)* <!-- PENDING: check-in API (Tuấn Anh, #45); check-in timeline API (Tuấn Anh, #45) -->; `PlacesViewModelTest`, `PlacesDtoTest` *(not on `main` yet)* <!-- PENDING: places and check-in screens (Tuấn Anh, #44 #45) -->; `docs/srs/10-work-plan.md` (W3-T2, W3-T8); former Q7.

**L5. Who can see my location, and for how long?** — Answer: Tuấn Anh
A share names either the whole family or explicit recipients, and every recipient must be an active member of the family. It always has a server-side `expiresAt`; after expiry or a manual stop, viewers see `SHARING_OFF`, and new samples are refused with `410` (`SHARE_EXPIRED` or `SHARE_REVOKED`). Starting a share is safe to retry: the same `commandId` returns the existing share.
*Source:* `api/src/modules/location/application/start-share.use-case.ts`; `api/src/modules/location/application/publish-location.use-case.ts`; `api/src/modules/location/domain/share-session.ts`.

**L6. Is the app useless when GPS is off?** — Answer: Huy
No. Creating a group, chat, moments, albums, comments and picking a place manually all keep working. Only the functions that need a GPS fix are disabled or switch to a fallback, and viewing the family map needs no GPS permission at all.
*Source:* `docs/srs/06-technical-architecture.md` (6.3); former Q3.

## 15.6. Offline and retries

**O1. If a user turns sharing off while the Internet is down, does it actually stop?** — Answer: Huy
A Stop that fails on the network keeps the "Sharing … · Stop" bar so the user can tap again *(not on `main` yet)* <!-- PENDING: start and stop sharing (Huy, #21) -->. Until it succeeds the share is still active on the phone, so the foreground loop keeps trying: offline every upload fails, but once the network returns one more fix can go out before the user taps Stop again *(not on `main` yet)* <!-- PENDING: repeated foreground location updates (Huy, #21) -->. The server-side stop has to wait for the reconnect, so we rely on time-limited sessions that expire on the server; we do not claim an instant server-side revoke while the device is offline. Signing out calls Stop first while the token is still valid, best effort for 5 seconds.
*Source:* `docs/srs/05-e2e-flows.md` (location flow, safeguard); former Q5; `SharingStatusViewModelTest`, `ShareSessionRepositoryImplTest` *(not on `main` yet)* <!-- PENDING: start and stop sharing (Huy, #21) -->; `ShareUpdateLoopTest` *(not on `main` yet)* <!-- PENDING: repeated foreground location updates (Huy, #21) -->.

**O2. The network drops and the app retries. How do you avoid duplicates?** — Answer: Bảo
Every create carries a key chosen by the client, stored under a unique constraint and scoped to its owner: `requestId` for families, `commandId` for location shares, `clientSampleId` for samples, `clientMessageId` for messages. A replay returns the original result, and the same key with a different body returns `409` (`REQUEST_ID_CONFLICT`, `COMMAND_ID_CONFLICT`, `CLIENT_MESSAGE_ID_REUSED`). Inbox rows are deduplicated the same way: a `MEMBER_JOINED` row is keyed by the membership, so a replayed claim or a rejoin of the same family notifies nobody twice *(not on `main` yet)* <!-- PENDING: notifications wiring for invite, moments and check-in (Văn Bảo, #43) -->. Family creation keys are kept even after the family is dissolved, so a late retry cannot recreate it.
*Source:* `docs/adr/0005-keep-family-creation-keys-after-dissolution.md`; `api/src/modules/family/application/family-management.use-cases.ts`; `docs/defense/auth-invite-revocation-questions.md` (Q7) *(in review: #113)*; `docs/contracts/idempotency.md` *(in review: #117, #156)*.

**O3. What happens to a message written while offline?** — Answer: Huy
It goes into a Room outbox row (`QUEUED`, `SENDING`, `SENT`, `FAILED`) keyed by its `clientMessageId`, and the thread shows "Sending…" at once *(not on `main` yet)* <!-- PENDING: chat outbox (Huy, #39); offline banner and delivery chips (Huy, #41) -->. A WorkManager job waits for a network, sends the rows oldest first with the same key, and survives an app kill; network errors, `401`, `408`, `429` and `5xx` retry with exponential backoff, any other `4xx` marks the row failed with "Not sent · Retry / Discard". The server stores it once whatever the number of attempts (O2). On `main` and the in-review stack the pending message lives only in the ViewModel.
*Source:* `docs/srs/04-specs-communication.md`; `app/.../core/outbox/` and `OutboxTest`, `OutboxWorkerTest` *(not on `main` yet)* <!-- PENDING: chat outbox (Huy, #39) -->; `app/.../ui/chat/thread/ChatThreadViewModel.kt` *(in review: #131, #139)*.

**O4. A member is removed while their phone is offline. What can they still see?** — Answer: Huy
The server rejects every API call from the moment of revocation, and the sync routes then answer `404`, which the sync contract tells the client to treat as "clear this family's cache". The phone keeps what it already has until it reconnects; a copy made earlier cannot be revoked instantly, and we say so openly. The server side of revocation is *(not on `main` yet)* <!-- PENDING: leave, transfer and remove member with revocation (Ngọc Anh, #30) -->, and in the Room cache a `404` on the family's members deletes that family's cached members, chats, messages and cursors, while sign-out clears every table *(not on `main` yet)* <!-- PENDING: Room offline cache (Huy, #38) -->. Queued outbox rows for that family fail on the `404` and are never resent *(not on `main` yet)* <!-- PENDING: chat outbox (Huy, #39) -->. The members screen drops that family's local data after a leave, or when a `404` says the user is no longer a member *(not on `main` yet)* <!-- PENDING: members screen: leave, transfer, remove (Ngọc Anh, #30) -->.
*Source:* `docs/srs/08-edge-cases.md`; `ChatRepositoryImplTest`, `CachePurgeTest` *(not on `main` yet)* <!-- PENDING: Room offline cache (Huy, #38) -->; `docs/srs/13-risks-and-limits.md`; `docs/contracts/sync.md` (error handling) *(in review: #144)*; `api/test/family-membership.e2e-spec.ts` T10 *(not on `main` yet)* <!-- PENDING: leave, transfer and remove member with revocation (Ngọc Anh, #30) -->; `FamilyMembersViewModelTest` *(not on `main` yet)* <!-- PENDING: members screen: leave, transfer, remove (Ngọc Anh, #30) -->.

## 15.7. Testing and quality

**T1. How do you test the system?** — Answer: Bảo
Four levels: unit tests of use cases with in-memory fakes and a fixed clock; integration tests of repositories on real PostgreSQL; end-to-end tests of the real app over real HTTP and WebSockets; and the T01–T15 scenarios on two real phones. The database is reset before every test. Lint, types, tests and the API contract check run on every pull request.
*Source:* `docs/srs/12-test-plan.md`; `docs/modules/chat-realtime.md` (6) *(in review: #111, #138)*.

**T2. Did your tests ever find a real bug?** — Answer: Bảo
Yes, four, all timing problems. Racing `POST /shares` with the same key returned `500`, because Prisma 7 with the `pg` adapter does not fill `meta.target` on a unique violation. A flaky e2e test was a real defect: the server closed the connection during an oversized upload, so a phone would see a reset instead of a `400` (15 failures in 300 runs before the fix, 0 in 1000 after). Two more flaky tests were a sync clock mismatch (C6) and two Android threads racing to handle a `4001` close, which made the app reconnect with an expired token.
*Source:* `docs/report/testing-and-results.md` (2.6, 2.9) *(in review: #147, #117, #140, #144, #136)*; `docs/modules/chat-realtime.md` (9) *(in review: #138)*.

**T3. Much of the code was written with AI agents. How do you trust it?** — Answer: Bảo
CI is the judge, not the agent's report: lint, types, unit and e2e tests run on every PR. Security-critical code (auth, `FamilyAccessPolicy`, invite claim, revocation, WebSocket rooms, idempotency, token refresh) is read line by line by a second person, and every outsider test is broken once on purpose to prove it can fail. Every author must be able to explain their PR, and code nobody can explain gets simplified or rewritten.
*Source:* `AGENTS.md` (Working with AI agents); `docs/srs/10-work-plan.md` (section 2).

**T4. How do you know the Android app can still read what the API sends?** — Answer: Bảo
Three checks. `oasdiff breaking` compares the OpenAPI document of every PR with its base and fails on a breaking change. An API e2e spec records the real response of every endpoint the app calls into `contracts/golden/`, and an Android test decodes each file with the production DTOs and checks every DTO field is present, so a rename fails on both sides. On release day, `release:check` runs `oasdiff` against the previous release and the security suites.
*Source:* `.github/workflows/api-contract.yml` *(in review: #118)*; `api/test/golden.e2e-spec.ts`, `app/.../GoldenContractTest.kt` *(in review: #159, #160)*; `docs/testing/security-checklist.md` (SEC-14, release day) *(in review: #157)*.

## 15.8. Limits

**X1. Is the API protected against brute force?** — Answer: Ngọc Anh
Not yet: there is no rate limiting on login, register, refresh, invite claim or chat send. Each login costs one 19 MiB Argon2 hash, so a burst is also a cheap denial of service. Rate limiting is planned (W2-N7, #124, still open on 1 Dec) and is required before any public release.
*Source:* `docs/defense/auth-invite-revocation-questions.md` (finding F2) *(in review: #113)*; `docs/report/limits-and-future-work.md` (L3) *(in review: #147)*.

**X2. What does the system openly not promise?** — Answer: Tuấn Anh
We cannot tell an uninstall or GPS switched off from a missing signal, and we cannot stop anyone from uninstalling or turning off permissions or the Internet. There is no secret tracking, no remote enabling of sharing, and no guaranteed refresh rate in the background or in Doze. Geofencing, push and SOS are never promised to always work, and the product is not ready for children before a legal, consent and store-policy review.
*Source:* `docs/srs/13-risks-and-limits.md` (13.1).

**X3. What would you fix first before a real deployment?** — Answer: Bảo
Rate limiting first, because it protects accounts. Then real-time hints across several servers through a shared bus, push notifications when the app is closed, and finishing photo messages (#42). Background sharing comes last, after a study of Android foreground-service rules and Google Play policy. The weak `JWT_SECRET` finding is already fixed: the API refuses to start with a secret under 32 bytes.
*Source:* `docs/report/limits-and-future-work.md` (4) *(in review: #147)*; `docs/defense/auth-invite-revocation-questions.md` (finding F5) *(in review: #113)*; `api/src/infrastructure/config/require-env.ts` *(in review: #129)*.

## 15.9. To add after the W4-H3 / W4-N3 / W4-T3 cross-reviews

> **Placeholder.** These cross-reviews were not written on 1 Dec 2026. Each adds five questions with answers: merge them into the themes above, dedupe against the existing questions, then delete this list.

- [ ] **W4-H3** (Huy reads Văn Bảo's chat and WebSocket code): 5 questions → 15.4 Chat and real-time. Answer: Bảo.
- [ ] **W4-N3** (Ngọc Anh reads Tuấn Anh's media storage and location code): 5 questions → 15.5 Location and privacy, and S1 (media access). Answer: Tuấn Anh.
- [ ] **W4-T3** (Tuấn Anh reads Huy's outbox and offline code once it is up for review, issues #38, #39, #40, #41): 5 questions → 15.6 Offline and retries; re-check O3 and O4 against the merged code. Answer: Huy.
- [ ] Repeat the auth review on the invite claim (#19) and on leave, transfer ownership and remove member (#30) (W2-N1, W2-N4, W2-N5) once they are up for review, then re-check U5, C3, O4, LD4 and S2. This work is Ngọc Anh's to own and review line by line.
- [ ] Once each *(in review: #N)* source is merged, remove the status note. Once a feature behind a `PENDING` marker lands, rewrite the answer from the code and remove the marker.

### 15.9.1. Draft questions to seed W4-T3: Android offline and sync — draft, owner to confirm

> **Draft — owner to confirm.** Written by Văn Bảo from the code on `main` and in open PRs on 1 Dec 2026, to give the W4-T3 review a starting point. Huy (answers) and Tuấn Anh (reviewer) confirm, correct or replace each one; nothing here is final until they do. Paths are under `app/app/src/main/java/com/familyconnect/app/`.

**OD1. Where does a message written offline live today, and what survives an app restart?** — Answer: Huy (draft)
In Room: the `sync_outbox` table, one row per message keyed by its UUID `clientMessageId`, sent by the unique WorkManager job `outbox` once a network is available *(not on `main` yet)* <!-- PENDING: chat outbox (Huy, #39) -->. A row left `SENDING` by a killed process is sent again with the same key; a photo's JPEG is kept in `filesDir/outbox/` and its media id is saved before the message is sent, so a retry never uploads twice. The unsent text in the composer is a draft in Room too, per conversation *(not on `main` yet)* <!-- PENDING: message drafts (Huy, #40) -->. Sign-out cancels the job, then clears every table and the queued photos, so nothing one user queued is sent after they sign out.
*Source:* `core/outbox/Outbox.kt`, `OutboxWorker.kt`, `core/drafts/Drafts.kt`; `OutboxTest`, `MigrationTest` *(not on `main` yet)* <!-- PENDING: chat outbox (Huy, #39); message drafts (Huy, #40) -->.

**OD2. After a day offline, how does the open chat catch up without downloading everything?** — Answer: Huy (draft)
It calls `GET /v1/conversations/{id}/messages/changes` from its sync cursor while `hasMore`, upserts changes by id and removes tombstones. Without a cursor the first call is a snapshot that replaces the stored rows, keeping local pending and failed rows. `SYNC_CURSOR_INVALID` drops the cursor and reloads. The cursor is saved in Room's `sync_metadata` together with each page in one transaction, so a restart resumes from it *(not on `main` yet)* <!-- PENDING: Room offline cache (Huy, #38) -->.
*Source:* `ui/chat/thread/ChatThreadViewModel.kt` (`catchUp`) *(in review: #151)*; `CacheDao.applyMessageChanges` *(not on `main` yet)* <!-- PENDING: Room offline cache (Huy, #38) -->; `docs/contracts/sync.md` *(in review: #144)*.

**OD3. What does the app do with the WebSocket when it goes to the background or the network drops?** — Answer: Huy (draft)
`RealtimeLifecycle` keeps the socket open only while the user is signed in and the app is in the foreground, and asks for a full refetch each time both become true. A dropped connection reconnects with backoff: 1 s doubling to 60 s with up to 25% jitter, reset after 60 s connected, so phones do not reconnect in lockstep after a server restart.
*Source:* `core/realtime/RealtimeLifecycle.kt`, `core/realtime/ReconnectBackoff.kt` *(in review: #135, #137)*.

**OD4. The access token expires while the phone is offline. What happens when it reconnects?** — Answer: Huy (draft)
The upgrade gets `401` (or an open socket gets close `4001`); the client refreshes once through `AuthSession` and reconnects with the new token. If the refresh is rejected, the session has ended and the user is signed out; if it fails for a network reason, the session is kept and the client retries with backoff. A race that made a `4001` look like a network drop was found by flaky tests and fixed.
*Source:* `core/realtime/RealtimeClient.kt` *(in review: #136)*; `core/session/AuthSession.kt`.

**OD5. How does the map tell a live position from an old one?** — Answer: Huy (draft)
It shows the server's freshness status, not a guess from the phone: `FRESH`, `STALE` ("Last seen", drawn at 70% opacity), `UNKNOWN` or `SHARING_OFF`. The map reads `GET /v1/families/{id}/locations` every 30 seconds while it is visible and when the Family sheet opens; if a refresh fails, `FRESH` pins drop to `STALE`, so nobody is called live when the server cannot confirm it *(not on `main` yet)* <!-- PENDING: family map from the locations API (Huy, #22) -->. Low accuracy comes from the server's `accuracyLow` flag, and `SHARING_OFF` never draws a marker. The offline work also downgrades a `FRESH` pin to `STALE` once its sample is over 2 minutes old, whatever the server said when the list was fetched *(not on `main` yet)* <!-- PENDING: offline banner and delivery chips (Huy, #41) -->.
*Source:* `model/MemberPin.kt`, `ui/home/familymap/FreshnessBadge.kt`, `ui/home/OpenStreetMap.kt` (on `main`); `repository/familymaprepository/FamilyMapRepositoryImpl.kt`, `FamilyMapViewModel.kt` *(not on `main` yet)* <!-- PENDING: family map from the locations API (Huy, #22) -->; `MemberPin.freshAt` *(not on `main` yet)* <!-- PENDING: offline banner and delivery chips (Huy, #41) -->.

**OD6. The app is killed while sharing, or another person signs in on the same phone. What happens to the share?** — Answer: Huy (draft)
The active share (id, family, expiry, recipients and the owner's profile id) is saved in a DataStore and restored on launch, so the Stop bar comes back; a share past its expiry is dropped. Restore checks `/v1/me`: another profile's share is dropped locally without calling Stop, because its token is not ours and the server ends it at expiry. A second share cannot start while one is active, even after a restart; the share screen shows the current share with "Stop sharing" and "Stop and start new" *(not on `main` yet)* <!-- PENDING: start and stop sharing (Huy, #21) -->. Restore also asks the server with `GET /v1/shares?owner=me&active=true` (T11): a saved share the server does not list is dropped without Stop or re-create, a running server share is adopted so it can be stopped, and an answer older than a newer local start or stop is ignored; offline, the verified saved share is kept *(not on `main` yet)* <!-- PENDING: list my active shares API (Huy, Tuấn Anh, #50); share reconcile and stop on location loss (Huy, #50) -->.
*Source:* `repository/sharesessionrepository/ShareSessionRepositoryImpl.kt`, `ShareSessionRepositoryImplTest` *(not on `main` yet)* <!-- PENDING: start and stop sharing (Huy, #21); share reconcile and stop on location loss (Huy, #50) -->; `api/test/my-shares.e2e-spec.ts` *(not on `main` yet)* <!-- PENDING: list my active shares API (Huy, Tuấn Anh, #50) -->.

**OD7. Location permission is revoked while the map is open. What does the app do?** — Answer: Huy (draft)
One pure rule decides: revoked or system Location off → stop (cancel the in-flight fix, drop the blue dot, collect nothing); precise downgraded to approximate → keep going with coarse fixes and a banner; offline or airplane mode → keep the fix with a hint, since GPS works without network. A banner links to the right settings screen, and when the cause is fixed the map resumes without a tap; chat and moments are untouched (T04) *(not on `main` yet)* <!-- PENDING: location permission recovery (Huy, #50) -->. A revoke or Location off also stops an active share, even with the map's own location off, shows a toast and never resumes it; a failed Stop is retried on the next permission, Location or network change, and approximate or offline keep the share *(not on `main` yet)* <!-- PENDING: share reconcile and stop on location loss (Huy, #50) -->.
*Source:* `core/location/LocationRecovery.kt`, `LocationAccessTest`, `HomeViewModelTest` *(not on `main` yet)* <!-- PENDING: location permission recovery (Huy, #50); share reconcile and stop on location loss (Huy, #50) -->.

### 15.9.2. Draft questions to seed W4-N3: location and Moments — draft, owner to confirm

> **Draft — owner to confirm.** Written by Văn Bảo from the code on `main` and in open PRs on 1 Dec 2026, to give the W4-N3 review a starting point. Tuấn Anh (answers) and Ngọc Anh (reviewer) confirm, correct or replace each one. Paths are under `api/src/modules/location/`.

**LD1. Can a member upload a location to someone else's share?** — Answer: Tuấn Anh (draft)
No. `PublishLocationUseCase` loads the share and answers `404` unless its owner is the caller from the JWT; the owner of a new share also comes from the JWT, never from the body. Both rules have a test that was broken once on purpose and went red.
*Source:* `application/publish-location.use-case.ts`, `presentation/location-shares.controller.ts`; `api/test/security-checklist.e2e-spec.ts` › SEC-07 *(in review: #157)*.

**LD2. What stops a late or replayed sample from overwriting a newer position?** — Answer: Tuấn Anh (draft)
Two guards in one repository write: a sample with an already-seen `(share_id, client_sample_id)` is ignored, and a sample whose `seq` is not above the share's `last_seq` is ignored, both with `204`. `received_at` is always the server's clock, so a phone cannot make an old point look fresh.
*Source:* `application/publish-location.use-case.ts`; `infrastructure/prisma-location-share.repository.ts`; migration `20261128_location_last_seq`.

**LD3. What if the phone's clock is wrong?** — Answer: Tuấn Anh (draft)
A `capturedAt` more than 5 minutes in the future is refused on upload with `400`, and freshness ignores `capturedAt`: it is computed from the server's `received_at` (`FRESH` up to 2 minutes, then `STALE`). A stored sample with an implausible capture time is reported as `UNKNOWN` instead of live.
*Source:* `domain/location-freshness.ts`, `application/publish-location.use-case.ts`.

**LD4. A member is removed while sharing. Does the family keep seeing them?** — Answer: Tuấn Anh (draft)
Not once revocation lands: leave and remove member set the member's `ACTIVE` shares in that family to `STOPPED` and delete their recipient rows in the same transaction, so the Owner's map no longer shows them, and an upload to the old share id gets `410 SHARE_REVOKED` *(not on `main` yet)* <!-- PENDING: leave, transfer and remove member with revocation (Ngọc Anh, #30) -->; the app's members screen calls leave, remove and transfer *(not on `main` yet)* <!-- PENDING: members screen: leave, transfer, remove (Ngọc Anh, #30) -->. On `main` today the gap is still there and pinned by an `it.failing` test, which becomes `it` when #157 and the revocation work meet.
*Source:* `api/test/security-checklist.e2e-spec.ts` (`it.failing` "ends a revoked member's share so the family stops seeing it") *(in review: #157)*; `api/test/family-membership.e2e-spec.ts` "stops the shares of a member who leaves too (SEC-09)" *(not on `main` yet)* <!-- PENDING: leave, transfer and remove member with revocation (Ngọc Anh, #30) -->.

**LD5. Starting a share from a flaky network: how many shares do you get?** — Answer: Tuấn Anh (draft)
One. The `commandId` is unique per owner, so a retry returns the existing share; a retry with another family, expiry or recipient set gets `409 COMMAND_ID_CONFLICT`, and a retry after losing membership gets `404`. Concurrent retries used to return `500` because of the Prisma 7 error shape; the repository now recognises both shapes.
*Source:* `application/start-share.use-case.ts`, `infrastructure/prisma-location-share.repository.ts`; `api/test/idempotency.e2e-spec.ts` *(in review: #117, #156)*.

**LD6. How are Moments photos kept private?** — Answer: Tuấn Anh (draft)
Upload checks membership before reading the body, accepts JPEG, PNG or WebP by magic bytes up to 10 MB (`413`, `415`), and re-encodes with sharp so EXIF, GPS and other metadata are dropped; the file gets a random 128-bit name on a private volume and the storage key is never returned *(not on `main` yet)* <!-- PENDING: private photo storage (Tuấn Anh, #32) -->. `GET /v1/media/{id}` streams a moment's photo only to active members of its family while the moment exists, and to nobody once it is deleted, with `Cache-Control: private, no-store` and the same `404` for outsiders *(not on `main` yet)* <!-- PENDING: post a moment (Tuấn Anh, #33); moments feed, detail, edit and delete (Tuấn Anh, #34) -->. On the phone, photos come from the Photo Picker (no storage permission), are re-encoded to JPEG before upload, and are loaded with the auth header, never from a public URL *(not on `main` yet)* <!-- PENDING: moments screens (Huy, Tuấn Anh, Ngọc Anh, #33 #34 #35) -->.
*Source:* `docs/srs/04-specs-moments.md` ("Done when"); `api/src/modules/media/`, `api/test/media.e2e-spec.ts` *(not on `main` yet)* <!-- PENDING: private photo storage (Tuấn Anh, #32) -->; `api/src/modules/moments/application/moment-attachment-access.ts`, `api/test/moments-feed.e2e-spec.ts` *(not on `main` yet)* <!-- PENDING: post a moment (Tuấn Anh, #33); moments feed, detail, edit and delete (Tuấn Anh, #34) -->.
