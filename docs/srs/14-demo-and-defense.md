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

Status on 1 Dec 2026: *(in review: #N)* means the source is in a pull request that is not merged yet; `<!-- VERIFY -->` means the claim must be re-checked against the final `main` before the defense.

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
Swagger (OpenAPI) is the contract, and the Kotlin DTOs must match it. On every pull request, CI exports the OpenAPI document of the branch and of its base and runs `oasdiff breaking`; a deliberate break needs a new `/v2` route or the `breaking-change-approved` label. The WebSocket contract cannot be written in OpenAPI, so it is a separate document, and clients ignore unknown events and fields.
*Source:* `docs/srs/06-api-versioning.md`; `docs/modules/chat-realtime.md` (6.5) *(in review: #118, #120)*.

## 15.2. Security and authorization

**S1. How do you keep people outside the family from seeing photos and locations?** — Answer: Ngọc Anh
The server checks the JWT, the Auth Session and the membership inside the use case of every endpoint; `JwtAuthGuard` only authenticates. For locations, the repository returns only shares that are family-visible or name the caller as a recipient, so Android never receives everything to filter in the UI. Photos are stored privately and served through an endpoint that checks membership; there are no public URLs.
*Source:* `docs/srs/06-technical-architecture.md` (6.2, 6.6); `api/src/modules/location/application/get-family-locations.use-case.ts`; former Q6. <!-- VERIFY: media storage is not on main yet; W4-N3 reviews it -->

**S2. A user from another family guesses an id. What does the API return, and why not `403`?** — Answer: Ngọc Anh
`404 NOT_FOUND`, with the same body as for an id that does not exist, so an attacker cannot probe which ids exist. `FamilyAccessPolicy` turns an empty membership-scoped query into `NotFoundError`, and the membership filter is inside the query itself, so there is no gap between loading and checking. Only an active member of that family can get `403` (for example a `MEMBER` creating an invite), because a member already knows the family exists.
*Source:* `api/src/modules/family/application/family-access.policy.ts`; `api/test/family.e2e-spec.ts`; `docs/defense/auth-invite-revocation-questions.md` (Q5) *(in review: #113)*; `docs/modules/chat-realtime.md` (Q4) *(in review: #138)*.

**S3. How do you know your security tests actually test something?** — Answer: Bảo
Each outsider test has a control: an active member must not get `404`, so a wrong URL cannot make the outsider test pass by accident. The author of each PR removed the check once and saw the test go red, and the reviewer repeats this. The route-coverage suite reads every route the server actually mounts, so a new route missing from the security table fails CI. `expectOutsider404` compares the body as well as the status, and has its own test that feeds it a leaking response.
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
It is 80 random bits written as 16 Crockford Base32 characters, and only its SHA-256 hash is stored; the raw token appears only in the `201` response. It lives 900 seconds by default (60–3600 allowed), with the expiry taken from the server clock. Guessing a live token takes about 2^79 tries, and single use and expiry are enforced at claim. <!-- VERIFY: invite claim (W2-N1) was not on main on 1 Dec -->
*Source:* `api/src/modules/family/application/create-family-invite.use-case.ts`; `docs/defense/auth-invite-revocation-questions.md` (Q4) *(in review: #113)*.

## 15.4. Chat and real-time

**C1. Two phones send the same message at the same time because of a retry. Why is there only one row?** — Answer: Bảo
The client reuses one `clientMessageId` per message, and `messages` has `UNIQUE(sender_id, client_message_id)`. The repository runs `INSERT … ON CONFLICT DO NOTHING` and then reads by that key, so the loser reads the winner's row and both requests return the same server id. An e2e test fires identical requests in parallel and counts one row; reusing the key with another body returns `409`.
*Source:* `docs/modules/chat-realtime.md` (4.1, Q1) *(in review: #122, #138)*.

**C2. Why does the WebSocket send only ids instead of the message itself?** — Answer: Bảo
So there is one read path with one authorization check: every read goes through REST, which checks active membership on every request. A lost, duplicated or late hint is then harmless, because the client refetches. `toWireHint` enforces this in code: it copies only the listed fields, and each must be a UUID.
*Source:* `docs/adr/0003-websocket-hints-on-fastify-esm.md`; `docs/modules/chat-realtime.md` (Q2) *(in review: #126, #138)*.

**C3. A member is removed, or logs out, while their socket is open. What can they still see?** — Answer: Bảo
Nothing new: their next REST call returns `404`, and the revocation use case evicts all their sockets from that family room and remembers the eviction, so a socket still loading its rooms cannot rejoin. Logout closes that session's sockets with `4001`, and every socket closes when its access token expires (at most 15 minutes). The known gap is a logout during the handshake itself, also bounded by token expiry. <!-- VERIFY: the W2-N5 revocation use case must call FamilyRoomEviction -->
*Source:* `docs/modules/chat-realtime.md` (4.4, 8, Q3) *(in review: #126, #128, #138)*; `docs/defense/auth-invite-revocation-questions.md` (finding F4) *(in review: #113)*.

**C4. What does a phone miss when the app is offline or killed?** — Answer: Bảo
Hints are not delivered, and there is no push when the app is killed (FCM is optional and not built). The app refetches over REST on start, on resume and after every `ready` frame, so it catches up when it opens. If a network blocks WebSocket, the fallback is the same refetch on a timer, with no extra server code. <!-- VERIFY: Android refetch hooks (#137, #143) -->
*Source:* `docs/srs/06-technical-architecture.md` (6.2); `docs/modules/chat-realtime.md` (8, item 7) *(in review: #138)*.

## 15.5. Location and privacy

**L1. If a member uninstalls the app, how do you locate them?** — Answer: Tuấn Anh
We cannot: the data source is gone. The system does not pretend to know where that person is; it shows only what was updated earlier, if still permitted, with a stale state, and the sharing session expires on the server. FamilyConnect is not parental surveillance.
*Source:* `docs/srs/13-risks-and-limits.md` (13.1); former Q1.

**L2. Does GPS keep running when the app is closed?** — Answer: Tuấn Anh
The MVP does not promise that. We share in the foreground or on a manual action, to keep permission control and a product we can demonstrate. Background sharing needs research on location permissions, foreground services and the limits of each Android version, so it is future work.
*Source:* `docs/srs/06-technical-architecture.md` (6.3); `docs/srs/13-risks-and-limits.md` (13.1); former Q2.

**L3. How does the app decide that a location is live or stale?** — Answer: Tuấn Anh
The server decides from its own `received_at`, never from the phone's clock: `FRESH` up to 2 minutes, `STALE` after that, `UNKNOWN` with no sample or a capture time more than 5 minutes in the future, and `SHARING_OFF` once the share is expired or revoked. Accuracy worse than 100 m adds an `accuracyLow` flag but never changes the status.
*Source:* `api/src/modules/location/domain/location-freshness.ts`; `docs/srs/06-technical-architecture.md` (6.4).

**L4. What if GPS error makes an "arrived" notification wrong?** — Answer: Tuấn Anh
The MVP uses manual check-in with source `MANUAL`, marked `UNVERIFIED` unless the server's distance check on the submitted fix passes with good enough accuracy; the client cannot set `VERIFIED`. Accuracy is shown clearly. Automatic geofencing is an advanced proof of concept and is never promised to be accurate. <!-- VERIFY: the check-in backend (W3-T2) was not on main on 1 Dec -->
*Source:* `docs/srs/10-work-plan.md` (W3-T2, W3-T8); former Q7.

**L5. Who can see my location, and for how long?** — Answer: Tuấn Anh
A share names either the whole family or explicit recipients, and every recipient must be an active member of the family. It always has a server-side `expiresAt`; after expiry or a manual stop, viewers see `SHARING_OFF`, and new samples are refused with `410` (`SHARE_EXPIRED` or `SHARE_REVOKED`). Starting a share is safe to retry: the same `commandId` returns the existing share.
*Source:* `api/src/modules/location/application/start-share.use-case.ts`; `api/src/modules/location/application/publish-location.use-case.ts`; `api/src/modules/location/domain/share-session.ts`.

**L6. Is the app useless when GPS is off?** — Answer: Huy
No. Creating a group, chat, moments, albums, comments and picking a place manually all keep working. Only the functions that need a GPS fix are disabled or switch to a fallback, and viewing the family map needs no GPS permission at all.
*Source:* `docs/srs/06-technical-architecture.md` (6.3); former Q3.

## 15.6. Offline and retries

**O1. If a user turns sharing off while the Internet is down, does it actually stop?** — Answer: Huy
The device stops collecting and sending new data immediately, but the server-side revoke has to wait for the reconnect. We limit the risk with time-limited sessions that expire on the server; we do not claim an instant server-side revoke while the device is offline.
*Source:* `docs/srs/05-e2e-flows.md` (location flow, safeguard); former Q5.

**O2. The network drops and the app retries. How do you avoid duplicates?** — Answer: Bảo
Every create carries a key chosen by the client, stored under a unique constraint and scoped to its owner: `requestId` for families, `commandId` for location shares, `clientMessageId` for messages. A replay returns the original result, and the same key with a different body returns `409`. Family creation keys are kept even after the family is dissolved, so a late retry cannot recreate it.
*Source:* `docs/adr/0005-keep-family-creation-keys-after-dissolution.md`; `api/src/modules/family/application/family-management.use-cases.ts`; `docs/defense/auth-invite-revocation-questions.md` (Q7) *(in review: #113)*; `docs/contracts/idempotency.md` *(in review: #117)*.

**O3. What happens to a message written while offline?** — Answer: Huy
It goes into the Room outbox with its `clientMessageId` and shows a state of `QUEUED`, `SENDING`, `SENT` or `FAILED`. WorkManager retries it after reconnecting, and the server's unique key makes the retry safe (O2). <!-- VERIFY: Huy's Android outbox against the final code; W4-T3 reviews it -->
*Source:* `docs/srs/04-specs-communication.md`; `docs/srs/05-e2e-flows.md`.

**O4. A member is removed while their phone is offline. What can they still see?** — Answer: Huy
The server rejects every API call from the moment of revocation. The phone keeps its old cache until it reconnects and then deletes that family's cache; a copy made earlier cannot be revoked instantly, and we say so openly. <!-- VERIFY: cache purge on Android -->
*Source:* `docs/srs/08-edge-cases.md`; `docs/srs/13-risks-and-limits.md`.

## 15.7. Testing and quality

**T1. How do you test the system?** — Answer: Bảo
Four levels: unit tests of use cases with in-memory fakes and a fixed clock; integration tests of repositories on real PostgreSQL; end-to-end tests of the real app over real HTTP and WebSockets; and the T01–T15 scenarios on two real phones. The database is reset before every test. Lint, types, tests and the API contract check run on every pull request.
*Source:* `docs/srs/12-test-plan.md`; `docs/modules/chat-realtime.md` (6) *(in review: #111, #138)*.

**T2. Did your tests ever find a real bug?** — Answer: Bảo
Yes, two. The idempotency audit found that racing `POST /shares` with the same key returned `500`, because Prisma 7 with the `pg` adapter does not fill `meta.target` on a unique violation. A flaky e2e test (about one failure in ten runs) was a real defect: the server closed the connection during an oversized upload, so a phone would see a reset instead of a `400`. We fixed the server, not the test, and it went from 15 failures in 300 runs to 0 in 1000.
*Source:* `docs/report/testing-and-results.md` (2.6, 2.9) *(in review: #147, #117, #140)*.

**T3. Much of the code was written with AI agents. How do you trust it?** — Answer: Bảo
CI is the judge, not the agent's report: lint, types, unit and e2e tests run on every PR. Security-critical code (auth, `FamilyAccessPolicy`, invite claim, revocation, WebSocket rooms, idempotency, token refresh) is read line by line by a second person, and every outsider test is broken once on purpose to prove it can fail. Every author must be able to explain their PR, and code nobody can explain gets simplified or rewritten.
*Source:* `AGENTS.md` (Working with AI agents); `docs/srs/10-work-plan.md` (section 2).

## 15.8. Limits

**X1. Is the API protected against brute force?** — Answer: Ngọc Anh
Not yet: there is no rate limiting on login, register, refresh, invite claim or chat send. Each login costs one 19 MiB Argon2 hash, so a burst is also a cheap denial of service. Rate limiting is planned (W2-N7, #124) and is required before any public release. <!-- VERIFY: #124 status -->
*Source:* `docs/defense/auth-invite-revocation-questions.md` (finding F2) *(in review: #113)*; `docs/report/limits-and-future-work.md` (L3) *(in review: #147)*.

**X2. What does the system openly not promise?** — Answer: Tuấn Anh
We cannot tell an uninstall or GPS switched off from a missing signal, and we cannot stop anyone from uninstalling or turning off permissions or the Internet. There is no secret tracking, no remote enabling of sharing, and no guaranteed refresh rate in the background or in Doze. Geofencing, push and SOS are never promised to always work, and the product is not ready for children before a legal, consent and store-policy review.
*Source:* `docs/srs/13-risks-and-limits.md` (13.1).

**X3. What would you fix first before a real deployment?** — Answer: Bảo
Rate limiting first, because it protects accounts. Then a minimum strength check for `JWT_SECRET` (today only a non-empty value is required), real-time hints across several servers through a shared bus, and push notifications when the app is closed. Background sharing comes last, after a study of Android foreground-service rules and Google Play policy. <!-- VERIFY: final order with the report chapter -->
*Source:* `docs/report/limits-and-future-work.md` (4) *(in review: #147)*; `docs/defense/auth-invite-revocation-questions.md` (finding F5) *(in review: #113)*.

## 15.9. To add after the W4-H3 / W4-N3 / W4-T3 cross-reviews

> **Placeholder.** These cross-reviews were not written on 1 Dec 2026. Each adds five questions with answers: merge them into the themes above, dedupe against the existing questions, then delete this list.

- [ ] **W4-H3** (Huy reads Văn Bảo's chat and WebSocket code): 5 questions → 15.4 Chat and real-time. Answer: Bảo.
- [ ] **W4-N3** (Ngọc Anh reads Tuấn Anh's media storage and location code): 5 questions → 15.5 Location and privacy, and S1 (media access). Answer: Tuấn Anh.
- [ ] **W4-T3** (Tuấn Anh reads Huy's outbox and offline code): 5 questions → 15.6 Offline and retries; resolve the `VERIFY` in O3 and O4. Answer: Huy.
- [ ] Repeat the auth review on the invite claim, leave and transfer ownership, and remove member PRs (W2-N1, W2-N4, W2-N5), then re-check U5, C3 and S2.
- [ ] Once each *(in review: #N)* source is merged, re-check the answer and remove the marker.
