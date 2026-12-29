# 14. Demo Script for the Instructor

**Setting:** a family with A and B, using two Android phones.

1. **Onboarding:** A creates a FamilyConnect family and generates a QR code; B scans it (or opens the invite link) and joins.
2. **Location:** A taps Share Location for 30 minutes and the app asks for permission; B sees A's marker with the time and accuracy.
3. **Context:** A moves a short distance (or simulates GPS with the Android Emulator in a clearly labeled technical demo); B sees the location update while A's sharing mode is on and A's app is open. When A stops moving, the Context screen shows the update interval growing to 90 s.
4. **Control:** A taps Stop Sharing; B refreshes and can no longer query the shared location.
5. **Check-in:** A picks the school and checks in manually; B sees the new event in the timeline.
6. **Moments:** A takes a photo, turns on Add location and writes a caption; B reacts and comments.
7. **Chat:** B writes in the family chat; A replies and sends a location snapshot.
8. **Failure:** Turn off A's network and show the Context screen reacting; compose a message into the outbox; B sees the age of the old location instead of "is here now"; turn the network back on and the sync creates no duplicate.
9. **Permission:** Revoke A's GPS; the app does not crash and chat/feed keep running.
10. **Security:** Use an account from another group to try to read a private moment/location; the API rejects it.

**Demo conclusion:** it shows an application that adapts to the user's context and environmental conditions; the team does not need to dig deep into the Android OS.

---


# 15. Defense Questions and Answers

Each answer is short enough to say aloud (four sentences at most). **Answer** names who answers first: **Bảo** (Văn Bảo: chat, real-time, test harness), **Ngọc Anh** (auth, family, invites), **Tuấn Anh** (location, media, pervasive computing), **Huy** (Android, map, offline). **Source** points to the code or document behind the answer; code paths are under `api/` and Android paths under `app/app/src/main/java/com/familyconnect/app/` unless stated. In the rehearsal (W5-B6), each member also answers questions about a module they did not write.

Status: every answer and source below was checked against `main` at `56e2649d` on 22 Dec 2026, and every cited test name exists there (`git grep`). On 29 Dec the open markers were resolved for `v1.0.0-rc9`, and A6, L12 and L13 were added. Merged pull requests are cited as #N. Work that is not built or not measured is named with its issue; say "not built yet" or "not measured" if asked. The rehearsal plan for W5-B6 is in [`docs/defense/rehearsal-plan.md`](../defense/rehearsal-plan.md). The cross-reviews folded in here are [`auth-invite-revocation-questions.md`](../defense/auth-invite-revocation-questions.md) (W4-B3, Văn Bảo on Ngọc Anh's code, re-checked 21 Dec) and [`media-location-questions.md`](../defense/media-location-questions.md) (W4-N3, Ngọc Anh on Tuấn Anh's code, 17 Dec). A third review, [`offline-questions.md`](../defense/offline-questions.md) (W4-T3, Tuấn Anh on Huy's code), stands on its own (Section 15.9).

Earlier numbering of this section (used in the slide notes of the testing and limits slides): Q1 → L1, Q2 → L2, Q3 → L6, Q4 → A2, Q5 → O1, Q6 → S1, Q7 → L4, Q8 → A3. The W4-N3 drafts LD1–LD6 of the 1 Dec version are now L7–L11 and S1.

## 15.1. Architecture

**A1. How is the backend organised, and how do you stop the layers from mixing?** — Answer: Bảo
Each module has four layers (`domain`, `application`, `infrastructure`, `presentation`), and dependencies point inward only. `eslint-plugin-boundaries` fails the build on a wrong-way import, and a module calls another module only through an application port, never its infrastructure. Controllers call exactly one use case, and authorization lives in the use case, so REST and WebSocket share one checking path.
*Source:* `docs/srs/06-technical-architecture.md` (6.6); `api/eslint.config.mjs`; `docs/modules/chat-realtime.md` (2); `AGENTS.md` (Correctness).

**A2. How do you prove this is Pervasive Computing and not just a social network?** — Answer: Tuấn Anh
The product reacts to the context of location, time, accuracy, connectivity, battery and permissions. The UI and the business flow change by themselves: stale markers, permission fallback, manual check-in, offline outbox, sharing-session expiry, and an update interval that follows speed, battery and accuracy.
*Source:* `docs/srs/09-pervasive-computing.md`; `docs/modules/location-moments.md` (4, 5); former Q4.

**A3. Why not use AI?** — Answer: Tuấn Anh
The core of the problem lies in mobile context, synchronization, privacy and user interaction. The core functions need neither an AI model nor a training dataset; they rely on mobile APIs, rules and state machines, and backend security.
*Source:* former Q8.

**A4. Why one server with in-memory WebSocket rooms, and no Redis?** — Answer: Bảo
The MVP runs one API instance on one VPS, so an in-memory `RealtimeHub` is enough and has fewer moving parts. It sits behind the `HintPublisher` port, so a shared bus (Redis pub/sub or PostgreSQL `LISTEN/NOTIFY`) can replace it without touching the modules that publish. Scaling out would also need sticky sessions, and sign-out and eviction would have to reach every instance.
*Source:* `docs/srs/06-technical-architecture.md` (6.5: "No Redis, queues or Kubernetes in the MVP"); `docs/modules/chat-realtime.md` (7, 8.1).

**A5. How do the Android app and the API stay compatible?** — Answer: Bảo
Swagger (OpenAPI) is the contract, and the Kotlin DTOs must match it. On every pull request, CI exports the OpenAPI document of the branch and of its base and runs `oasdiff breaking` (#278); a deliberate break needs a new `/v2` route. The WebSocket contract cannot be written in OpenAPI, so it is a separate document, and clients ignore unknown events and fields. A build below `MIN_SUPPORTED_APP_VERSION` gets `426 APP_UPDATE_REQUIRED`, and the app shows a blocking "Update Family Connect" screen with "Update app", "View cached data" and "Log out" (#319).
*Source:* `docs/srs/06-api-versioning.md`; `.github/workflows/api.yml` (`openapi-breaking`); `api/test/app-version.e2e-spec.ts` "rejects an old Android build with 426 APP_UPDATE_REQUIRED"; `ui/auth/UpdateRequiredScreen.kt`, `ClientHeadersInterceptorTest`.

**A6. Did you write any algorithm yourselves, or only use libraries?** — Answer: Huy or Tuấn Anh
Both. Google's Fused Location gives the positions, MapLibre draws the map and a public OSRM server gives the road route. We wrote the part that decides what to do with the positions: a constant-velocity Kalman filter with a state machine that says moving or still, the rules that decide when to send, the planner that pauses GPS requests, and a simulator that replays journeys to compare policies. The Kalman filter is a known method, not our invention; our work is the implementation, the parameters and the evaluation, which used synthetic journeys only.
*Source:* `core/location/MovementEstimator.kt`, `EventUpdatePolicy.kt`, `AcquisitionPlanner.kt`; `MovementEstimatorTest`; `docs/srs/04-specs-location.md` (F29 extensions); `docs/report/location-moments-context.md` (4).

## 15.2. Security and authorization

**S1. How do you keep people outside the family from seeing photos and locations?** — Answer: Ngọc Anh
The server checks the JWT, the Auth Session and the membership inside the use case of every endpoint; `JwtAuthGuard` only authenticates. For locations, the repository returns only shares that are family-visible or name the caller as a recipient, so Android never receives everything to filter in the UI. Photos are re-encoded on upload so EXIF, GPS, XMP and IPTC are dropped, and stored under a random name on a private volume or a private Azure container with no public URL (#257, #277). `GET /v1/media/{id}` applies the owner module's rule: a Moment photo for the whole family, a chat photo only for readers of a conversation it was sent in (#354, ADR 0011), an unattached upload only for its uploader, and the same `404` for everyone else.
*Source:* `api/src/modules/location/application/get-family-locations.use-case.ts`; `api/src/modules/moments/` (`UploadMediaUseCase`, `SharpImageSanitizer`, `GetMediaStreamUseCase`); `api/test/moments.e2e-spec.ts` "strips 100% of EXIF and GPS tags from uploaded JPEG while keeping the image readable (Section 13)"; `api/test/chat-photo.e2e-spec.ts` "lets only conversation readers download a chat photo"; `docs/defense/media-location-questions.md` (Q1); former Q6.

**S2. A user from another family guesses an id. What does the API return, and why not `403`?** — Answer: Ngọc Anh
`404 NOT_FOUND`, with the same body as for an id that does not exist, so an attacker cannot probe which ids exist. `FamilyAccessPolicy` turns an empty membership-scoped query into `NotFoundError`, and the membership filter is inside the query itself, so there is no gap between loading and checking. Only an active member of that family can get `403` (for example a `MEMBER` creating an invite), because a member already knows the family exists.
*Source:* `api/src/modules/family/application/family-access.policy.ts`; `api/test/family.e2e-spec.ts` "returns the same not-found response for an outsider and a missing family"; `docs/defense/auth-invite-revocation-questions.md` (Q5); `docs/modules/chat-realtime.md` (Q4).

**S3. How do you know your security tests actually test something?** — Answer: Bảo
Each outsider test has a control: an active member must not get `404`, so a wrong URL cannot make the outsider test pass by accident. The author of each PR removed the check once and saw the test go red, and #338 and #340 added mutation-checked tests for family access and realtime delivery. The route-coverage suite (#272) reads every route the server actually mounts, so a new route missing from the security table fails CI; it covers moments, comments, reactions, media and invite revoke too. `expectOutsider404` compares the body as well as the status, and has its own test that feeds it a leaking response.
*Source:* `AGENTS.md` (Security); `api/test/route-security.e2e-spec.ts`; `api/test/harness.e2e-spec.ts` "fails expectOutsider404 when the response leaks the resource"; `docs/modules/chat-realtime.md` (6.2, 6.3, Q5).

**S4. What is the weakest point of `FamilyAccessPolicy`?** — Answer: Ngọc Anh
`requireAccessible` trusts the caller to pass a query that already applies the membership filter; nothing in the type system enforces it. A new use case with an unscoped query would compile and pass unit tests that use a fake. The mitigations are the route-wide outsider suite, the mutation-checked tests (#338), the route-by-role authorization review (#357), and reviewers checking every new `requireAccessible` call.
*Source:* `docs/defense/auth-invite-revocation-questions.md` (finding F6); `docs/testing/route-authorization.md`.

**S5. What if the Owner loses ownership at the same moment they create an invite?** — Answer: Ngọc Anh
The use case reads the caller's role through `lockActiveMemberRole` in the same transaction as the invite insert: it locks the Family row, then the caller's Profile row `FOR UPDATE`, then reads the membership `FOR SHARE`, the same Family → Profile order every lifecycle use case uses. A concurrent transaction that deactivates the Owner either waits for the invite to commit, or, if it committed first, the role read finds nothing and the request gets `404`. An e2e test holds the deactivation, lets it commit first, and expects `404`.
*Source:* `api/src/modules/family/infrastructure/prisma-family.repository.ts`; `api/test/family.e2e-spec.ts` "refuses a Family Invite when the Owner's concurrent deactivation commits first"; `docs/defense/auth-invite-revocation-questions.md` (Q6).

## 15.3. Auth and sessions

**U1. How do refresh tokens work, and what stops two parallel refreshes from both succeeding?** — Answer: Ngọc Anh
The refresh token is 32 random bytes, and only its SHA-256 hash is stored, so a database leak gives no usable token. Rotation runs in one transaction that locks the Auth Session row, re-reads the token, and refuses it if it is already rotated, ended or expired. Two concurrent refreshes queue on that lock: one gets `200`, the other `401`, and an e2e test asserts exactly that.
*Source:* `api/src/modules/auth/infrastructure/prisma-auth.repository.ts` (`rotate`); `api/test/auth.e2e-spec.ts` "rotates once after the access JWT expires and leaves the replacement valid"; `docs/defense/auth-invite-revocation-questions.md` (Q1).

**U2. After logout the access JWT still has up to 15 minutes left. Can it still read family data?** — Answer: Ngọc Anh
No. Every HTTP request and every WebSocket handshake checks that the Auth Session (`sid` in the JWT) is still active, not only the signature. Logout sets `ended_at` on the session, so the next request returns `401`, and that session's open sockets close with `4001` at once (#322); the algorithm is pinned to HS256, so `alg: none` is rejected.
*Source:* `api/src/modules/auth/application/auth.use-cases.ts`; `api/src/modules/auth/infrastructure/jwt-access-token.codec.ts`; `api/test/auth.e2e-spec.ts` "ends the matching session via a rotated token even when logout races a refresh"; `docs/adr/0004-end-auth-session-on-logout.md`; `docs/defense/auth-invite-revocation-questions.md` (Q2).

**U3. How are passwords stored, and can an attacker tell whether an email is registered?** — Answer: Ngọc Anh
Argon2id with 19 MiB memory, 2 iterations and parallelism 1, the first OWASP setting. Login runs Argon2 against a dummy hash for an unknown email and returns the same `401` as for a wrong password, so login does not leak which emails exist. Register does: a duplicate email returns `409 EMAIL_ALREADY_EXISTS`, a product choice from the spec so the app can show a clear message; the `REGISTER_IP` rate limit (10 per hour) slows probing but does not remove the signal.
*Source:* `api/src/modules/auth/infrastructure/argon2-password-hasher.ts`; `api/src/shared/rate-limit-policies.ts`; `api/test/auth.e2e-spec.ts` "normalizes registration fields, preserves the password, and maps duplicate and invalid credentials"; `docs/defense/auth-invite-revocation-questions.md` (Q3).

**U4. Someone steals a refresh token and uses it first. What happens?** — Answer: Ngọc Anh
The real user's next refresh fails with `401`, but the attacker's new token stays valid until that session is logged out or its 30 days end. We do not end the session when a rotated token is replayed, so that a duplicate request cannot end it (ADR 0004). A lost refresh response still signs the user out on that phone, which is rare (finding F8). This is an accepted medium risk; a middle ground is to end the session only when the replay comes more than a few seconds after rotation.
*Source:* `docs/adr/0004-end-auth-session-on-logout.md`; `docs/defense/auth-invite-revocation-questions.md` (findings F1 and F8).

**U5. How is a Family Invite token generated, stored and claimed?** — Answer: Ngọc Anh
It is 80 random bits written as 16 Crockford Base32 characters, only its SHA-256 hash is stored, and it lives 900 seconds by default (60–3600 allowed) from the server clock; guessing a live token takes about 2^79 tries, and preview and claim are rate limited per IP and per Profile. `POST /v1/invites/claim` locks Family → Profile → invite in one transaction, so two people racing one code give one `201` and one `409 INVITE_ALREADY_USED`; an unknown code gets `404`, an expired or revoked one `410 INVITE_UNAVAILABLE`, and a caller already in a family `409 ALREADY_IN_FAMILY`. The original claimant's retry gets `200` with no second membership (ADR 0006), and the Owner revokes an unused invite with `POST /v1/families/{id}/invites/{inviteId}/revoke` (#241, #309).
*Source:* `api/src/modules/family/application/create-family-invite.use-case.ts`, `claim-family-invite.use-case.ts`; `api/test/family.e2e-spec.ts` "lets only one Profile join when they claim the same Family Invite concurrently", "revokes an outstanding invite once, then claim returns 410"; `docs/defense/auth-invite-revocation-questions.md` (Q4, Q8).

**U6. What is inside the QR code, and can a malicious QR make the app do something?** — Answer: Ngọc Anh
The QR holds only the 16-character token; the "Share invite" text carries `https://<host>/join#<code>`, with the token in the fragment, which browsers never send to a server. The scanner is the Google code scanner from Play services, so the app needs no camera permission; it extracts a token from a raw code, a `…/join#<code>` link or `familyconnect://join#<code>`, and anything else shows "This isn't a Family invite QR code" with nothing sent. A valid scan, typed code or link only starts a preview that shows the family name: nothing is claimed until the user taps Join (#246, #309). The parser does not check the link's host, so a foreign link with a valid-looking token still only previews; the `/join` page runs a small inline script that reads the fragment and makes no network request.
*Source:* `ui/family/invite/InviteTokenParser.kt`, `JoinFamilyViewModel.kt`, `InviteTokenParserTest`, `FamilyInviteViewModelTest`; `api/src/public-links.controller.ts`, `api/test/public-links.e2e-spec.ts`; `docs/adr/0010-shareable-family-invite-link-and-preview.md`.

## 15.4. Chat and real-time

**C1. Two phones send the same message at the same time because of a retry. Why is there only one row?** — Answer: Bảo
The client reuses one `clientMessageId` per message, and `messages` has `UNIQUE(sender_id, client_message_id)`. The repository runs `INSERT … ON CONFLICT DO NOTHING` and then reads by that key, so the loser reads the winner's row and both requests return the same server id. An e2e test fires identical requests in parallel and counts one row; reusing the key with another body returns `409 CLIENT_MESSAGE_ID_REUSED`.
*Source:* `api/test/chat.e2e-spec.ts` "stores one row when duplicates race (T13)", "answers 409 when a clientMessageId is reused with another body"; `docs/modules/chat-realtime.md` (4.1, Q1).

**C2. Why does the WebSocket send only ids instead of the message itself?** — Answer: Bảo
So there is one read path with one authorization check: every read goes through REST, which checks active membership on every request. A lost, duplicated or late hint is then harmless, because the client refetches. `toWireHint` enforces this in code: it copies only the listed fields, and each must be a UUID; the hub also re-checks each recipient's access before every delivery.
*Source:* `docs/adr/0003-websocket-hints-on-fastify-esm.md`; `api/src/modules/realtime/application/hint.ts`; `docs/modules/chat-realtime.md` (4.3, Q2).

**C3. A member is removed, or logs out, while their socket is open. What can they still see?** — Answer: Bảo
Nothing new: their next REST call returns `404`. Removal stops their shares, removes them from recipient lists and sets `left_at` on their conversations in one transaction (#289); the hub re-checks access before every hint, so their sockets get nothing more, and after commit the cleanup worker evicts them from the family's rooms. Logout closes that session's sockets with `4001` at once (#322), a second token check after the socket registers closes the handshake gap, and every socket also closes when its access token expires (#318).
*Source:* `api/test/realtime.e2e-spec.ts` "stops hints on an open socket once the Owner removes the member, before any eviction task runs", "closes a signed-out session's open sockets with 4001 at once, and no others"; `api/test/family-lifecycle.e2e-spec.ts` "owner remove revokes the member; guards protect owner, self, inactive and outsider targets"; `docs/modules/chat-realtime.md` (4.4, Q3); `docs/defense/auth-invite-revocation-questions.md` (Q9, finding F4).

**C4. What does a phone miss when the app is offline or killed?** — Answer: Bảo
Hints are not delivered, and there is no push when the app is killed (FCM is optional and not built). The app keeps the socket open only while it is on screen; each time it comes back it reconnects, the server sends `ready`, and the open screens refetch over REST, showing the Room cache meanwhile. The API also has cursor sync routes (`.../changes`) for members, messages, moments and notifications, but the Android app does not call them yet: it reloads the latest page instead.
*Source:* `docs/srs/06-technical-architecture.md` (6.2); `ui/MainActivity.kt` (`realtime.setForeground`); `core/realtime/RealtimeRefetch.kt`; `docs/modules/chat-realtime.md` (4.3, 8.2).

**C5. Your sync cursor carries a timestamp. Why can't a client edit it to read more?** — Answer: Bảo
The cursor is a position, not a permission, so it is unsigned on purpose. Every `.../changes` route checks active membership before it reads the cursor, and the query only reads that one stream, so an edited cursor can only move inside data the caller may already read; tombstones are also clamped to when their membership started. A cursor for another stream gets `400 SYNC_CURSOR_INVALID`, and an outsider or removed member gets `404` whatever cursor it sends.
*Source:* `api/src/shared/sync-cursor.ts`; `docs/contracts/sync.md`; `api/test/sync-messages.e2e-spec.ts` "rejects a cursor from another conversation's stream", "returns 404 to a member removed while offline, even with a valid cursor"; `docs/modules/chat-realtime.md` (4.6, Q6).

**C6. How can sync miss a message, and how did you prevent it?** — Answer: Bảo
A row is sent when its `(updated_at, id)` is after the client's cursor. Rows used to be stamped by the API server's clock while cursors were measured on the database clock, so on a server running behind the database a new message could be stamped before a cursor already sent, and that phone never got it. Database triggers now stamp every insert and update with `clock_timestamp()`, and the cursor never goes past 5 seconds behind the database clock.
*Source:* `api/prisma/migrations/20261211_family_members_updated_at`, `20261212_chat_messages_updated_at`, `20261212_sync_moments_notifications`; `api/test/sync-messages.e2e-spec.ts` "pages through every change exactly once, also rows stamped in the same millisecond"; `docs/modules/chat-realtime.md` (9.1).

**C7. How is a location sent in chat different from live location sharing?** — Answer: Bảo
A chat location is a snapshot: one point with accuracy and capture time, validated like a location sample (ranges, capture time at most 5 minutes ahead of the server). The repository has no update method, so it can never move, and resending other coordinates under the same `clientMessageId` returns `409`. It creates no share and starts no tracking (T09); hints and inbox rows carry ids only, never coordinates. On Android the map-pin button in the group composer takes one fix and sends it (#331).
*Source:* `api/src/modules/chat/domain/message-content.ts`; `api/test/chat-location.e2e-spec.ts` "never changes a stored snapshot when the same message is resent"; `ui/chat/ChatViewModel.kt` (`sendSnapshot`).

## 15.5. Location and privacy

**L1. If a member uninstalls the app, how do you locate them?** — Answer: Tuấn Anh
We cannot: the data source is gone. The system does not pretend to know where that person is; it shows only what was updated earlier, if still permitted, with a stale state, and the sharing session expires on the server. FamilyConnect is not parental surveillance.
*Source:* `docs/srs/13-risks-and-limits.md` (13.1); former Q1.

**L2. Does GPS keep running when the app is closed?** — Answer: Tuấn Anh
Not in the release build. We share in the foreground or on a manual action, to keep permission control and a product we can demonstrate; while a share is active and the app is open, the app checks every 5 s whether an update is due and sends one every 15, 30 or 90 s depending on speed, battery and accuracy, and the share bar says "Updates pause when the app is closed". A background foreground-service proof of concept exists in debug builds only (#359, `BACKGROUND_SHARING`), and it was not verified on real phones (#259).
*Source:* `docs/srs/06-technical-architecture.md` (6.3); `ui/home/share/ForegroundShareUpdates.kt`; `core/location/BackgroundSharing.kt`; `app/app/build.gradle.kts`; `docs/modules/location-moments.md` (5.2, 7); former Q2.

**L3. How does the app decide that a location is live or stale?** — Answer: Tuấn Anh
The server decides from its own `received_at`, never from the phone's clock: `FRESH` up to 2 minutes, `STALE` after that, `UNKNOWN` with no sample or a capture time more than 5 minutes in the future, and `SHARING_OFF` once the share is expired or revoked. Accuracy worse than 100 m adds an `accuracyLow` flag but never changes the status. The app also downgrades a `FRESH` pin to `STALE` once its sample is over 2 minutes old, so an offline phone never shows "Live" (#334).
*Source:* `api/src/modules/location/domain/location-freshness.ts`; `model/MemberPin.kt`, `MemberFreshnessTest`; `docs/srs/06-technical-architecture.md` (6.4); `docs/defense/media-location-questions.md` (Q3).

**L4. What if GPS error makes an "arrived" notification wrong?** — Answer: Tuấn Anh
The MVP uses manual check-in with source `MANUAL`, marked `VERIFIED` only when the submitted fix is within the place's own radius (1–10 000 m, set when the place is saved) and accurate to 100 m or better, otherwise `UNVERIFIED`; the server computes it, so the client cannot set it (#294). There is no fix-age check on a check-in, and a replay with a changed place or type gets `409 REQUEST_ID_CONFLICT` (#332). Automatic geofencing is not built (#258, closed as not planned). The Check-in screen shows the server's `MANUAL` and `VERIFIED`/`UNVERIFIED` labels (#297).
*Source:* `api/src/modules/location/domain/saved-place.ts` (`verifyCheckin`), `place-proximity.ts`; `api/test/location-saved-places.e2e-spec.ts` "records MANUAL IN and OUT, computes verification, and pages the timeline"; `PlacesViewModelTest`, `CheckInViewModelTest`; former Q7.

**L5. Who can see my location, and for how long?** — Answer: Tuấn Anh
A share names either the whole family or explicit recipients, and every recipient must be an active member of the family. It always has a server-side `expiresAt`; after expiry or a manual stop, viewers see `SHARING_OFF`, and new samples are refused with `410` (`SHARE_EXPIRED` or `SHARE_REVOKED`). Recipients can be changed during a share (`PATCH /v1/shares/{id}`), and the removed recipient stops seeing it at once.
*Source:* `api/src/modules/location/application/start-share.use-case.ts`, `publish-location.use-case.ts`, `update-share.use-case.ts`; `api/test/location-sharing.e2e-spec.ts` "T03: immediately hides A1 from A3 after PATCH removes A3"; `docs/defense/media-location-questions.md` (Q4).

**L6. Is the app useless when GPS is off?** — Answer: Huy
No. Creating a group, chat, moments, albums, comments and saved places all keep working; the map says "Location is off. Chat and Moments are still available." Only the functions that need a GPS fix are disabled or switch to a fallback, and viewing the family map needs no GPS permission at all.
*Source:* `docs/srs/06-technical-architecture.md` (6.3); `ui/home/HomeScreen.kt`; former Q3.

**L7. Can a member upload a location to someone else's share?** — Answer: Tuấn Anh
No. `PublishLocationUseCase` answers `404` unless the share's owner is the caller from the JWT, and the owner of a new share also comes from the JWT; a forged `ownerUserId` in the body is stripped by the validation whitelist. Coordinates must be in range and the share must be active and unexpired.
*Source:* `api/src/modules/location/application/publish-location.use-case.ts`; `api/test/location-sharing.e2e-spec.ts` (T02/T03 start every share with a forged `ownerUserId`); `docs/defense/media-location-questions.md` (Q5).

**L8. What stops a late or replayed sample, or a wrong phone clock, from overwriting a newer position?** — Answer: Tuấn Anh
A sample with an already-seen `(share_id, client_sample_id)` is ignored, and a sample whose `seq` is not above the share's `last_seq` is ignored, both with `204`; a concurrent-publish test on PostgreSQL proves the order holds (#345). `received_at` is always the server's clock, and a `capturedAt` more than 5 minutes in the future is refused with `400`, so a phone cannot make an old point look fresh.
*Source:* `api/src/modules/location/infrastructure/prisma-location-share.repository.ts`; migration `20261128_location_last_seq`; `docs/defense/media-location-questions.md` (Q3).

**L9. A member is removed while sharing. Does the family keep seeing them?** — Answer: Tuấn Anh
No. Leave and remove stop the member's active shares in that family and delete their recipient rows in the same transaction (#289), so the map no longer shows them. Publishing with the old share id and the old JWT gets `404` and writes nothing, and a member who left cannot start a new share.
*Source:* `api/test/location-sharing.e2e-spec.ts` "stops the old share when the Owner removes the member, so publishing with it writes nothing"; `api/test/family-lifecycle.e2e-spec.ts` "member leave revokes shares, recipients and conversations, then replays idempotently", "a member who left cannot create an ACTIVE share after revocation commits".

**L10. Starting a share from a flaky network: how many shares do you get?** — Answer: Tuấn Anh
One. The `commandId` is unique per owner (#311), so a retry returns the existing share; a retry with another family or expiry gets `409 COMMAND_ID_CONFLICT` (recipients are not compared, because they may change after creation), and a retry after losing membership gets `404` (#283). Concurrent retries used to return `500` because of the Prisma 7 error shape; the repository now recognises both shapes (#279).
*Source:* `api/src/modules/location/application/start-share.use-case.ts`; `api/test/idempotency.e2e-spec.ts` "stores one share when the same commandId races"; `docs/contracts/idempotency.md`.

**L11. How does orphan photo cleanup avoid deleting a photo that is still being attached?** — Answer: Tuấn Anh
A photo is an orphan when it is older than 24 hours and no moment or chat message points at it. The worker locks the candidate rows, re-checks both references under the lock, and deletes the row and queues the file deletion in one transaction; an attach that arrives later fails on the foreign key instead of losing the photo silently. The known gap: a chat photo left in the offline queue for more than 24 hours can be cleaned up, so that send then fails with `404` (W4-N3 finding F3).
*Source:* `api/src/modules/moments/infrastructure/orphan-media-cleanup.worker.spec.ts`; `api/test/retention.integration-spec.ts`; `docs/adr/0009-location-retention-and-orphan-media-cleanup.md`; `docs/defense/media-location-questions.md` (Q2, F3).

**L12. Does anybody outside your system receive a location?** — Answer: Huy or Tuấn Anh
Yes, in one case. When a person taps "Measure distance from me", the app sends their own coordinates and the member's coordinates to the public OSRM server to get the road route, without names or account data, and again when one of them has moved more than 50 m. Without an answer it shows a straight line. The map tiles only reveal which area is being viewed. For a public release we would run our own route server or name the service in the privacy text.
*Source:* `di/RoutingModule.kt`, `repository/routerepository/RouteRepositoryImpl.kt`, `ui/home/familymap/MemberRouteViewModel.kt`; `docs/report/limits-and-future-work.md` (L13).

**L13. Why does deleting an account send a request instead of deleting at once?** — Answer: Ngọc Anh
It was a deliberate cut (#49, ADR 0008). Deleting a Profile touches the family's ownership, conversations of other people, photo files and backups, so for the course we record the request and an operator handles it by hand; the app says so before the person confirms. The honest limits: nobody is notified, there is no admin page, and the deletion procedure itself has not been written or tested. Until then a person can stop all sharing at once and delete their own posts and picture.
*Source:* `docs/adr/0008-profile-wide-location-sharing-controls.md`; `docs/srs/04-specs-communication.md` (F22); `api/test/privacy.e2e-spec.ts`; `deploy/README.md` (Data deletion requests).

## 15.6. Offline and retries

**O1. If a user turns sharing off while the Internet is down, does it actually stop?** — Answer: Huy
Not on the server until the network returns. The app records the unconfirmed stop and retries it, and it blocks a new share while a stop-all is pending; meanwhile the share is still active on the server. So we rely on time-limited sessions that the server expires by itself, and we do not claim an instant server-side revoke while the device is offline.
*Source:* `docs/srs/05-e2e-flows.md` (location flow, safeguard); `core/location/LocationSharingController.kt`, `ActiveShareStore.kt`, `LocationSharingControllerTest`, `LocalActiveShareStoreTest`; `docs/modules/location-moments.md` (3.3, 3.4); former Q5.

**O2. The network drops and the app retries. How do you avoid duplicates?** — Answer: Bảo
Every create carries a key chosen by the client, stored under a unique constraint and scoped to its owner: `requestId` for families, moments and check-ins, `commandId` for location shares, `clientSampleId` for samples, `clientMessageId` for messages and `clientCommentId` for comments (#356). A replay returns the original result, and the same key with a different body returns `409` (`REQUEST_ID_CONFLICT`, `COMMAND_ID_CONFLICT`, `CLIENT_MESSAGE_ID_REUSED`). Inbox rows are deduplicated too: a replayed claim adds no `MEMBER_JOINED` row, while a real rejoin is a new membership and is announced again. Family creation keys are kept even after the family is dissolved, so a late retry cannot recreate it.
*Source:* `docs/contracts/idempotency.md` (#279, #330); `docs/adr/0005-keep-family-creation-keys-after-dissolution.md`; `api/src/modules/family/application/claim-family-invite.use-case.ts`; `docs/defense/auth-invite-revocation-questions.md` (Q7).

**O3. What happens to a message written while offline?** — Answer: Huy
It goes into the Room `sync_outbox` table (`QUEUED`, `SENDING`, `SENT`, `FAILED`) keyed by its `clientMessageId`, and the thread shows "Sending…" at once (#293, #334). A unique WorkManager job sends queued rows oldest first with the same key and survives an app kill; network errors and `5xx` retry with exponential backoff up to 8 attempts, a `426` marks the row failed until the app is updated, and a `404` drops that conversation's queued rows (#351). The server stores it once whatever the number of attempts (O2).
*Source:* `docs/srs/04-specs-communication.md`; `core/outbox/MessageOutbox.kt`, `OutboxWorker.kt`, `RoomMessageOutboxTest`.

**O4. A member is removed while their phone is offline. What can they still see?** — Answer: Huy
The server rejects every API call from the moment of revocation (#289), and the sync routes answer `404`, which the sync contract tells the client to treat as "clear this family's cache". The phone keeps what it already has until it reconnects; a copy made earlier cannot be revoked instantly, and we say so openly. When the app gets a `404` for that family's members, chat or moments, it deletes that family's cached data (#287), queued messages for it are dropped and never resent, and sign-out clears every table.
*Source:* `docs/srs/08-edge-cases.md`; `docs/srs/13-risks-and-limits.md`; `docs/contracts/sync.md` (error handling); `core/cache/CachePurger.kt`, `CachePolicyTest`; `api/test/sync-messages.e2e-spec.ts` "returns 404 to a member removed while offline, even with a valid cursor".

## 15.7. Testing and quality

**T1. How do you test the system?** — Answer: Bảo
Four levels: unit tests of use cases with in-memory fakes and a fixed clock; integration tests of repositories on real PostgreSQL; end-to-end tests of the real app over real HTTP and WebSockets; and the T01–T15 scenarios by hand, so far on emulators and not on two real phones. The database is reset before every test. Lint, types, unit, integration and e2e tests and the API contract check run on every pull request.
*Source:* `docs/srs/12-test-plan.md`; `docs/report/testing-and-results.md` (2); `docs/modules/chat-realtime.md` (6).

**T2. Did your tests ever find a real bug?** — Answer: Bảo
Yes, four timing bugs. Racing `POST /shares` with the same key returned `500`, because Prisma 7 with the `pg` adapter does not fill `meta.target` on a unique violation (#279). A flaky e2e test was a real defect: the server closed the connection during an oversized upload, so a phone would see a reset instead of a `400` (20 failed runs in 50 before the fix, 0 in 50 after, #249). Two more were a sync clock mismatch (C6) and two Android threads racing to handle a `4001` close, which made the app reconnect with an expired token (fixed in #302).
*Source:* `docs/report/testing-and-results.md` (2.6, 2.9); `docs/modules/chat-realtime.md` (9).

**T3. Much of the code was written with AI agents. How do you trust it?** — Answer: Bảo
CI is the judge, not the agent's report: lint, types, unit and e2e tests run on every PR. Security-critical code (auth, `FamilyAccessPolicy`, invite claim, revocation, WebSocket rooms, idempotency, token refresh) must be read line by line by a second person, and every outsider test is broken once on purpose to prove it can fail; for some realtime PRs that second read was done by an AI security reviewer and the human read is still owed, which we say openly. Every author must be able to explain their PR, and code nobody can explain gets simplified or rewritten.
*Source:* `AGENTS.md` (Working with AI agents); `docs/srs/10-work-plan.md` (section 2); `docs/modules/chat-realtime.md` (5, 8.7).

**T4. How do you know the Android app can still read what the API sends?** — Answer: Bảo
Two checks run on every PR. `oasdiff breaking` compares the OpenAPI document with the base branch and fails on a breaking change (#278). An API e2e spec records the real responses of the endpoints the app calls into `contracts/golden/`, and an Android test decodes each file with the production DTOs and checks every DTO field is present, so a rename fails on both sides (#281). A release-day comparison against the previous release is not automated; it was run by hand on 22 Dec and showed no changes.
*Source:* `.github/workflows/api.yml`; `api/test/golden.e2e-spec.ts`, `GoldenContractTest`; `docs/testing/security-checklist.md`.

## 15.8. Limits

**X1. Is the API protected against brute force?** — Answer: Ngọc Anh
Partly. Register, login (per IP and per email) and invite create, preview and claim are rate limited (#247); `refresh` and chat send are not, and the counters live in memory, which is right for one instance but not for several. Each login costs one 19 MiB Argon2 hash, so the login limit is also what keeps a burst from becoming a cheap denial of service.
*Source:* `api/src/shared/rate-limit-policies.ts`, `rate-limit.guard.ts`; `api/test/rate-limit.e2e-spec.ts`; `docs/defense/auth-invite-revocation-questions.md` (finding F2).

**X2. What does the system openly not promise?** — Answer: Tuấn Anh
We cannot tell an uninstall or GPS switched off from a missing signal, and we cannot stop anyone from uninstalling or turning off permissions or the Internet. There is no secret tracking, no remote enabling of sharing, and no guaranteed refresh rate in the background or in Doze. Geofencing, push and help requests are never promised to always work, and the product is not ready for children before a legal, consent and store-policy review.
*Source:* `docs/srs/13-risks-and-limits.md` (13.1); `docs/modules/chat-realtime.md` (Q7).

**X3. What would you fix first before a real deployment?** — Answer: Bảo
A minimum strength check for `JWT_SECRET`: today the API only checks that it is set, so a short secret could be brute-forced offline. Then a rate limit on refresh and chat send with a shared store, real-time hints across several servers through a shared bus, and push notifications when the app is closed. Background sharing comes last, after real-device evidence and a study of Android foreground-service rules and Google Play policy.
*Source:* `api/src/infrastructure/config/require-env.ts`; `docs/defense/auth-invite-revocation-questions.md` (findings F2, F5); `docs/report/limits-and-future-work.md` (4); `docs/modules/chat-realtime.md` (8).

## 15.9. Cross-reviews and practice questions

- **W4-T3** (Tuấn Anh reads Huy's outbox and offline code) is done: five questions with answers and two findings in [`offline-questions.md`](../defense/offline-questions.md). They go with 15.6.
- **W4-H3** (Huy reads Văn Bảo's chat and WebSocket code): no written review was found on 29 Dec 2026. Use 15.4 and `docs/modules/chat-realtime.md` (10) to practise.

### 15.9.1. Extra practice questions: Android offline and sync

> Written by Văn Bảo from the code, last checked on 22 Dec 2026. **Huy has not confirmed these answers.** Where they overlap with `offline-questions.md`, use that review.

**OD1. Where does a message written offline live, and what survives an app restart?** — Answer: Huy (draft)
In Room: the `sync_outbox` table, one row per message keyed by its UUID `clientMessageId`, sent by the unique WorkManager job once a network is available. A row left `SENDING` for over a minute by a killed process is queued again with the same key. Moment and message drafts are kept too and restored after process death (#296). Sign-out cancels the job, then clears every table and the queued photos, so nothing one user queued is sent after they sign out.
*Source:* `core/outbox/MessageOutbox.kt`, `OutboxStore.kt`, `OutboxWorker.kt`, `core/drafts/DraftStore.kt`; `RoomMessageOutboxTest`, `RoomDraftStoreTest`.

**OD2. After a day offline, how does the open chat catch up?** — Answer: Huy (draft)
It shows the Room cache at once, then reloads the latest history page over REST when the screen opens or the socket sends `ready`. The API's `GET /v1/conversations/{id}/messages/changes` cursor sync exists, but the app does not use it yet, so messages older than the first page appear only when the user scrolls with "Load older messages".
*Source:* `api/chat/ChatRepository.kt`, `ui/chat/ChatViewModel.kt`; `docs/contracts/sync.md`.

**OD3. What does the app do with the WebSocket when it goes to the background or the network drops?** — Answer: Huy (draft)
The socket is open only while the app is on screen (`MainActivity.onStart`/`onStop`), and a screen rotation keeps it. A dropped connection reconnects with backoff: 1 s doubling to 60 s with up to 25% jitter, reset after 60 s connected, so phones do not reconnect in lockstep after a server restart.
*Source:* `core/realtime/RealtimeClient.kt`, `ReconnectBackoff.kt`; `ReconnectBackoffTest`, `RealtimeClientTest`.

**OD4. The access token expires while the phone is offline. What happens when it reconnects?** — Answer: Huy (draft)
The upgrade gets `401` (or an open socket gets close `4001`); the client refreshes once and reconnects with the new token. If the refresh is rejected, the session has ended and the user is signed out; if it fails for a network reason, the session is kept and the client retries with backoff. A race that made a `4001` look like a network drop was found by flaky tests and fixed in #302.
*Source:* `core/realtime/RealtimeClient.kt`, `OkHttpRealtimeConnector.kt`; `core/session/AuthSession.kt`; `OkHttpRealtimeConnectorTest`, `AuthSessionTest`.

**OD5. How does the map tell a live position from an old one?** — Answer: Huy (draft)
It shows the server's freshness status: `FRESH` ("Live"), `STALE` ("Last seen", drawn at 70% opacity), `UNKNOWN` or `SHARING_OFF`, which draw no marker. The map reloads `GET /v1/families/{id}/locations` every 15 seconds while it is visible (the app also listens for a `location.updated` hint, but the API does not publish one yet), and it downgrades a `FRESH` pin to `STALE` once its sample is over 2 minutes old, so nobody is called live when the server cannot confirm it.
*Source:* `model/MemberPin.kt`, `ui/home/familymap/FreshnessBadge.kt`, `FamilyMapViewModel.kt`; `MemberFreshnessTest`, `FamilyMapViewModelTest`.

**OD6. The app is killed while sharing. What happens to the share?** — Answer: Huy (draft)
The active share and any unconfirmed command are saved in `LocalActiveShareStore` and restored on launch, so the share bar comes back; restore asks the server for the share's status, so a share the server no longer has is dropped and an unconfirmed stop is sent again.
*Source:* `core/location/ActiveShareStore.kt`, `LocationSharingController.kt`; `ShareRecoveryTest`, `LocalActiveShareStoreTest`.

**OD7. Location permission is revoked while sharing. What does the app do?** — Answer: Huy (draft)
The next update finds the permission gone, stops the share and shows "Location access is off, so sharing stopped." (#348); it never resumes it by itself. The map shows "Location is off. Chat and Moments are still available." with a button to the system settings, and chat and moments are untouched (T04).
*Source:* `core/location/LocationSharingController.kt`, `ui/home/HomeViewModel.kt`; `LocationSharingControllerTest`, `HomeViewModelTest`.
