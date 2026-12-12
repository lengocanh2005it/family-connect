# Testing and Results

> Draft for W5-B2 (issue #66). Author: Văn Bảo. The chapter number is assigned when the report is compiled (W5-N1).
> Automated numbers come from GitHub Actions runs on 30 Nov 2026 (UTC) of the open pull requests and an integration branch (all of Văn Bảo's open PRs merged on `main`). Before submission, replace them with the CI run of the final `main` and the `v1.0.0` tag; the method stays the same.
> Cells marked `TBD (W4-B2 / W5-B1 device run)` are filled from the real-device runs ([runbook](../testing/device-run-runbook.md), #155). *(not on `main` yet)* names automated tests that are not merged: they count as evidence only once they merge; the `PENDING` marker after it names the owner and issue. `<!-- PENDING: … -->` names the device result, screen or release run a claim still waits for, and who owns it.

## 1. Goals

Testing in FamilyConnect has to answer three questions, in this order:

1. **Is the data private?** A user must never read or change the data of a family they do not belong to, and a revoked member must lose access at once (Section 12.2 of the SRS).
2. **Is the data correct under retries and races?** Mobile networks drop requests, so every create command is retried. A retry must never create a duplicate (T06, T13).
3. **Do the end-to-end scenarios work on real phones?** The fifteen mandatory demos T01–T15 (Section 12.1) are run on at least two Android devices (Section 12.3).

The first two are checked automatically on every pull request. The third needs people and devices and is reported in Section 4.

## 2. Test strategy

### 2.1 Test pyramid

```mermaid
flowchart TB
  M["Manual: T01–T15 on 2 real Android devices<br/>(W4-B2, W5-B1)"]
  E["API end-to-end: real AppModule, real HTTP and WebSocket,<br/>real PostgreSQL, per-test reset"]
  I["Integration: Prisma repositories and raw schema<br/>constraints against PostgreSQL"]
  U["Unit: API use cases with in-memory fakes and a fixed Clock;<br/>Android ViewModels with fakes and Turbine"]
  C["Static and contract: eslint boundaries, typecheck,<br/>oasdiff breaking, golden responses"]
  M --> E --> I --> U
  U --- C
```

| Level | Command | Runs against | Purpose |
|---|---|---|---|
| Unit (API) | `bun run test` | In-memory fakes of every port, fixed `Clock` | Business rules of each use case, fast and deterministic |
| Integration (API) | `bun run test:integration` | PostgreSQL | Each database constraint and trigger holds, including under concurrency |
| End-to-end (API) | `bun run test:e2e` | Real `AppModule` on a random port, PostgreSQL 16 | HTTP and WebSocket behaviour, authorization, idempotency |
| Unit (Android) | `./gradlew :app:testDebugUnitTest` | Fake repositories, Turbine, OkHttp `MockWebServer` | ViewModel state transitions, the WebSocket client, DTO decoding |
| Contract | `.github/workflows/api-contract.yml`; `contracts/golden/` | OpenAPI of the PR and of its base; recorded API responses | No breaking change on `/v1`; the Kotlin DTOs decode what the API sends |
| Release | `bun run release:check <previous tag>` | Previous release spec, security e2e suites | Release-day gate (W4-B4) |
| Manual | T01–T15 | Two phones, staging then production | The user-visible scenarios |

The API follows Clean Architecture (Section 6.6 of the SRS). Because use cases depend only on ports, most rules are tested without a database. Constraints that only the database can guarantee (uniqueness under races, `CHECK` rules, timestamp triggers) are tested against real PostgreSQL, never against a mock.

### 2.2 Unit tests with in-memory fakes

Each use case receives in-memory implementations of its repository and policy ports and a fixed `Clock`. Examples are `chat.use-cases.spec.ts`, `direct-conversation.use-cases.spec.ts`, `realtime-hub.spec.ts`, `notification.service.spec.ts`, `sync-cursor.spec.ts`, `location-freshness.spec.ts` and the auth use-case specs. A fixed clock makes expiry rules (share sessions, access tokens, invites) testable without waiting.

### 2.3 End-to-end tests on real PostgreSQL

A shared harness (`api/test/support/`, PR #111) gives every module the same tools:

- `startTestApp()` boots the application exactly like `main.ts` (Fastify, global configuration, WebSocket adapter) with a random 32-byte `JWT_SECRET`.
- `resetDatabase()` truncates every table except `_prisma_migrations` **before every test**. Table names are read from `pg_tables`, so a new table is covered without editing the harness. Suites run one at a time because they share one database.
- Fixtures `createUser`, `createFamily` and `loginAs` (through the real login endpoint), and the assertion `expectOutsider404`, which compares the status **and** the body `{ "code": "NOT_FOUND", "message": "Not found" }`.

CI runs the same suites against a `postgres:16` service container (`.github/workflows/api.yml`).

### 2.4 Route-coverage security suite

A security test written by hand only covers the routes its author remembered. `api/test/route-security.e2e-spec.ts` (PR #114) removes that dependency on memory:

1. A Fastify `onRoute` hook records every route the application **actually mounts**.
2. The list is compared with a `ROUTES` table. A mounted route that is missing from the table, or a table entry with no route, fails CI.
3. Every sensitive route gets four tests: the built path matches the pattern; an active member of family A is **not** refused (a control); a user of family B gets the outsider `404`; a guessed id gets the same `404`.
4. Public routes need a written exemption reason. Unfinished routes are marked `pending` and run as `it.failing`, so they turn red when implemented and force the author to add real checks.

The control test matters: without it, a typo in the path would also return `404`, and the outsider test would pass while testing nothing.

On top of the suite, `docs/testing/security-checklist.md` (PR #157) maps every line of SRS Section 12.2 to the tests that prove it (`SEC-01` to `SEC-15`, Section 3.2). A test reads Section 12.2 and fails CI when a line has no row, the rows are out of order, or a named test file does not exist, so the checklist cannot drift from the plan.

### 2.5 "A security test must be able to fail"

A passing security test proves nothing unless it is known to fail when the rule is missing. The team rule (`AGENTS.md`) is that the author, and then a reviewer, removes the check once and confirms the test goes red. The table lists the author's run, taken from each pull request; the reviewer re-runs it during review and records it in the PR.

| PR | Rule removed on purpose | Tests that went red | Reviewer re-run |
|---|---|---|---|
| #114 | Membership filter in `PrismaFamilyRepository.findForActiveMember`; then the member-list filter, the invite Owner check and the share-owner checks; then an unlisted route | 3 outsider tests (family, locations, shares); every sensitive route at least once; the registry test | open |
| #122 | `FamilyAccessPolicy` call in `ConversationAccessPolicy` | Outsider and inactive-member chat tests | open |
| #134 | Direct-message participant check (`isActiveParticipant`) | Third-member and left-participant tests | open |
| #126 | Eviction guard, or the room removal in `evictFromFamily` | 2 unit tests | open |
| #127 | Eviction as a no-op; one room for all families; the `ACTIVE` filter in `listForProfile` | 1 e2e test each | open |
| #128 | Socket disconnect in `LogoutUseCase` | 1 e2e and 1 unit test | open |
| #116 | `ACTIVE` filter and `count + 1` of the inbox write | 2 integration tests | open |
| #121 | `recipient_id` in the inbox scope | 2 e2e tests | open |
| #142 | `joinConversation` adding every socket; group chats dropped from the room list; family check in `ConversationAccessPolicy` | Outsider hint test; group hint tests; 2 route-security cases | open |
| #149 | Stream binding of the sync cursor; left-family tombstone | Notification sync e2e tests | open |
| #150 | Family check in `ConversationAccessPolicy.requireMember` | New outsider e2e tests and 4 unit tests | open |
| #152 | `@SkipMinimumAppVersion` on `refresh` | Old-build refresh test | open |
| #156 | Membership check in the share replay; the replay body comparison | Membership-loss test; three `409 COMMAND_ID_CONFLICT` tests | open |
| #157 | Owner taken from the request body; the `ownerUserId !== callerId` check on samples; the membership check in `GetFamilyLocationsUseCase`; a checklist row | SEC-07 (2 tests), SEC-09, the checklist doc test | open |
| #136 (Android) | `4001` treated as a normal close, rejected refresh ignored | 3 `RealtimeClientTest` cases | open |
| #143 (Android) | Conversation filter on hints; the inbox first-page merge | 3 tests | open |
| #159, #160 (contract) | A renamed field (`displayName` → `name`, `body` → `text`), a changed type, an unmapped golden file | API golden spec; `GoldenContractTest` | open |

The harness applies the same idea to itself: `harness.e2e-spec.ts` checks that `expectOutsider404` fails when a response leaks the resource.

### 2.6 Idempotency tests

`docs/contracts/idempotency.md` (PR #117) lists every mutating endpoint with its natural key, scope, replay behaviour and the test that covers it. The rule is a client-chosen key stored under a unique constraint and scoped to its owner; the server uses `INSERT … ON CONFLICT DO NOTHING` followed by a read. Tests fire identical requests in parallel and count the rows: T13 for chat messages, `commandId` for location shares, `requestId` for family creation. The same key with a different body is a client bug and returns `409` (`CLIENT_MESSAGE_ID_REUSED` for messages, also when a location snapshot changes; `COMMAND_ID_CONFLICT` for shares, PR #156; `REQUEST_ID_CONFLICT` for families).

The audit found a real defect: with the `@prisma/adapter-pg` driver, Prisma 7 does not set `meta.target` on a unique violation, so concurrent `POST /v1/shares` with the same key returned `[201, 500, 500, 500]`. The fix and its test are in PR #117 (in review); reverting the repository change brings the `500`s back. PR #156 closes the remaining gaps: a changed body on replay gets `409`, a replay after losing membership gets the outsider `404`, and a malformed share id on stop gets `400` instead of `500`.

### 2.7 Contract compatibility

The Android app decodes responses into Kotlin DTOs that must match the OpenAPI contract. Three checks protect it:

- **Every PR (PR #118).** A workflow exports the OpenAPI document of the branch and of its base with the same script and runs `oasdiff breaking`. Removing a required response field or a path fails the check. A deliberate break needs a new `/v2` route or the `breaking-change-approved` label from a reviewer who is not the author (SRS Section 6.7.8).
- **Golden responses (PRs #159, #160).** An API e2e spec writes the real response of every endpoint the app calls, plus the error envelopes, to `contracts/golden/` (25 files, volatile ids and times normalised). On Android, `GoldenContractTest` decodes each file with the production DTO and `Json`, and checks every DTO property exists in the JSON, so a renamed optional field cannot decode silently to `null`. A file with no producer or no DTO mapping fails.
- **Release day (PR #157).** `bun run release:check <previous tag>` runs `oasdiff breaking` against the previous release's spec and then the security e2e suites, and prints a PASS/FAIL summary for the release PR. Checked against `origin/main` (all PASS) and against a spec with one extra `/v1` path (FAIL, exit code 1).

The WebSocket contract cannot be expressed in OpenAPI; it is documented in `docs/contracts/realtime-hints.md`, and clients ignore unknown events and fields.

### 2.8 Android tests

Screens follow one template (ViewModel, `StateFlow`, sealed UI state). Each ViewModel with logic has a JVM unit test that uses a fake repository and Turbine to assert the sequence of emitted states (for example `Loading` → `Content` or `Error`). Ten ViewModel test classes are on `main` (login, chat mock, create group, family map, member route, share location, messages, capture, settings, template). The open chat, inbox and auth PRs bring the total on the integration branch to thirteen (adding chat thread, inbox, unread badge and register; the mock chat test is replaced). Non-ViewModel tests cover the realtime client against `MockWebServer` (`RealtimeClientTest`, `ReconnectBackoffTest`, `RealtimeLifecycleTest`), the chat merge logic (`ChatTimelineTest`), the session refresh (`AuthSessionTest`) and the golden contracts.

### 2.9 Case study: diagnosing a flaky test

The e2e test "maps HTTP parser failures to the Family Invite validation envelope" failed about one run in ten. It sends a body of about 1 MiB, larger than Fastify's `bodyLimit`.

- **Observation.** Failures were `TypeError: fetch failed` with cause `write EPIPE` or `write ECONNRESET`, never a wrong status code.
- **Root cause.** Fastify rejects the request from its `Content-Length` before reading the body and closes the connection while the client is still uploading. The unread bytes make the server's kernel send a TCP reset, which can reach the client before the response. A real Android client uploading an oversized photo would see the same reset instead of the `400 VALIDATION_FAILED` envelope.
- **Fix.** An `onSend` hook drains the unread body (capped at 8 MiB or 5 s) before replying (PR #140). The test itself was not changed.
- **Evidence.** The test in a loop: 5 of 50 runs failed before, 0 of 50 after (twice). A tight loop: 15 of 300 failed before, 0 of 1000 after with every CPU core busy.

The lesson is that a flaky test was a real product defect. Retrying or skipping the test would have hidden it. Two other flaky tests had the same shape:

- **Sync clock.** A sync e2e test failed now and then on a laptop. Rows were stamped by the API server's clock but compared with a cursor measured on the database clock, so a new message could fall behind a cursor already handed out and never reach that phone. Database triggers now stamp every insert with `clock_timestamp()` (PRs #144, #149), and `sync-updated-at.integration-spec.ts` sends a wrong timestamp on purpose to prove the database wins.
- **WebSocket `4001` race.** Three Android `RealtimeClientTest` cases were flaky on CI. Two OkHttp threads raced to finish the socket, and the writer could win and treat a `4001` (token expired) as a network drop, so the app reconnected with an expired token. The outcome is now decided before the close frame is sent, under an `AtomicBoolean` (PR #136).

## 3. Automated test results

### 3.1 Counts

All runs are GitHub Actions runs on 30 Nov 2026 (UTC; 1 Dec in Vietnam), all green. No single branch holds every open PR with every late fix yet, so the table lists the widest branch and the top of each stack. The final `main` replaces this table.

| Branch (PR) | Contains | API unit | API integration | API end-to-end | Android unit | CI run |
|---|---|---|---|---|---|---|
| `integration/vanbao-all` | 44 open PRs merged on `main` (not #156, #157, #159, #160, #162 or the database-clock fix) | 234 | 19 | 202 | 162 | [API 46518825908](https://github.com/lengocanh2005it/family-connect/actions/runs/46518825908), [Android 46518825951](https://github.com/lengocanh2005it/family-connect/actions/runs/46518825951) |
| `feat/w2b4-chat-message-types` (#150) | Chat, real time, inbox, sync and F18, with the database-clock fix | 230 | 16 | 197 | — | [46521624585](https://github.com/lengocanh2005it/family-connect/actions/runs/46521624585) |
| `test/golden-contracts-api` (#159) | #150 plus the golden contract spec | 230 | 16 | 214 | — | [46521719520](https://github.com/lengocanh2005it/family-connect/actions/runs/46521719520) |
| `feat/w3b8-security-checklist` (#157) | Security checklist tests, `release:check` | 173 | 12 | 177 | — | [46516473673](https://github.com/lengocanh2005it/family-connect/actions/runs/46516473673) |
| `fix/share-commandid-replay` (#156) | Share replay fixes on the idempotency audit | 94 | 2 | 76 | — | [46515905699](https://github.com/lengocanh2005it/family-connect/actions/runs/46515905699) |
| `feat/android-chat-location-messages` (#162) | Android chat stack, golden decoding, message types | — | — | — | 166 | [46520951722](https://github.com/lengocanh2005it/family-connect/actions/runs/46520951722) |

Android numbers count the `@Test` methods in `app/app/src/test` on that commit, because Gradle does not print a total; the integration-branch count matches its local run (162 tests). `oasdiff breaking` passed on every PR above that touches `api/` (integration branch: [API contract 46518825824](https://github.com/lengocanh2005it/family-connect/actions/runs/46518825824)); against a previous release it runs with `release:check` on release day. <!-- PENDING: release:check against the previous release tag runs on the v1.0.0 release day (W4-B4, Văn Bảo) -->

### 3.2 Security checklist (SRS Section 12.2)

From `docs/testing/security-checklist.md` (PR #157), with the golden contract PRs added to SEC-14.

| ID | Requirement (Section 12.2) | Covered by | Status |
|---|---|---|---|
| SEC-01 | Auth use cases use fakes and a controlled clock | Auth use-case unit specs; `auth-openapi.e2e-spec.ts` | Covered |
| SEC-02 | Concurrent refresh: one `200`, one `401` | `auth.e2e-spec.ts` | Covered |
| SEC-03 | Logout with a rotated token ends the session; HTTP and WebSocket reject it | `auth.e2e-spec.ts`; `realtime-rooms.e2e-spec.ts` (upgrade refused, socket closed with `4001`) | Covered |
| SEC-04 | Minimum version on register and login; refresh and logout exempt | `auth.e2e-spec.ts`; `app-version.e2e-spec.ts` (#152) | Covered |
| SEC-05 | Own Profile reads and updates only the caller | `auth.e2e-spec.ts` › Own Profile API | Covered |
| SEC-06 | Family A cannot read family B's moments, locations or messages | Route-coverage suite (#114, #142); chat, DM and realtime outsider tests | Partial: locations and messages covered on the route-coverage suite. Moments: outsider `404` on post, feed, detail, photo, edit, delete and comments in `moments.e2e-spec.ts`, `moments-feed.e2e-spec.ts`, `moment-comments.e2e-spec.ts` *(not on `main` yet)* <!-- PENDING: post a moment (Tuấn Anh, #33); moments feed, detail, edit and delete (Tuấn Anh, #34); moment comments (Tuấn Anh, #35) -->. The notifications wiring adds all 11 moments, comments and reactions routes to `ROUTES`, with the member control, outsider and guessed-id cases *(not on `main` yet)* <!-- PENDING: notifications wiring for invite, moments and check-in (Văn Bảo, #43) -->. Covered once the moments, reactions and notifications-wiring work merges. |
| SEC-07 | No forged `sender_id` or share owner | `chat.e2e-spec.ts` "ignores a forged sender"; `security-checklist.e2e-spec.ts` › SEC-07 | Covered |
| SEC-08 | An uninvited person cannot claim a used or expired QR | `invite-claim.e2e-spec.ts` *(not on `main` yet)* <!-- PENDING: invite claim (Ngọc Anh, #19); invite revoke (Ngọc Anh, #19) -->: expired, used, revoked and unknown codes get the same `410 INVITE_UNAVAILABLE` and create no membership; five users racing one code give one `201` and four `410` | Covered once invite claim merges |
| SEC-09 | A revoked member cannot read new locations, even with the old `share_id` | `security-checklist.e2e-spec.ts` › SEC-09; hub eviction tests | Partial on `main`: reads are refused at once, and the gap is pinned as `it.failing`. The revocation flow closes it *(not on `main` yet)* <!-- PENDING: leave, transfer and remove member with revocation (Ngọc Anh, #30) -->: `family-membership.e2e-spec.ts` "stops the shares of a member who leaves too (SEC-09)" and T10. When #157 and the revocation work meet, the `it.failing` becomes `it`. |
| SEC-10 | Private media, no public URL | `media.e2e-spec.ts` *(not on `main` yet)* <!-- PENDING: private photo storage (Tuấn Anh, #32) -->: EXIF and GPS stripped from the stored and downloaded copy; outsider, left member and unknown id all `404`; `Cache-Control: private, no-store`. `chat-photo.e2e-spec.ts` *(not on `main` yet)* <!-- PENDING: chat photo messages, API (Văn Bảo, #42) -->: a DM photo is `404` for a third family member | Covered once media storage (and the chat photo adapter for chat photos) merges |
| SEC-11 | Same `client_message_id`, `client_sample_id` or `requestId` creates no duplicate | Chat T13 and race tests; `chat-schema.integration-spec.ts`; family concurrent-create tests; idempotency audit (#117, #156) | Covered |
| SEC-12 | Family creation retries on real PostgreSQL | `family.e2e-spec.ts` | Covered |
| SEC-13 | Family reads use active memberships only | `family.e2e-spec.ts` | Covered |
| SEC-14 | `oasdiff`, golden requests and golden responses decoded by the Kotlin DTOs | `api-contract.yml` (#118); `release-check.sh` (#157); golden spec and `GoldenContractTest` (#159, #160) | Covered for responses. Golden *requests* from a previous release need a previous release. <!-- PENDING: needs the first release v1.0.0 to record golden requests --> |
| SEC-15 | A build below the minimum gets `426`; cached data stays readable | `app-version.e2e-spec.ts`; `auth-openapi.e2e-spec.ts` | Partial: the `426` is covered. The Room cache that keeps data readable is *(not on `main` yet)* <!-- PENDING: Room offline cache (Huy, #38) -->. The update-required screen is *(not on `main` yet)* <!-- PENDING: update-required screen (Ngọc Anh, #54) -->: `AppUpdateInterceptor` raises a blocking screen on `426 APP_UPDATE_REQUIRED` with the minimum version and an Update button, and "View saved data" returns to the app under a banner, so screens keep what they already show (`AppUpdateInterceptorTest`, `AppUpdateViewModelTest`). <!-- PENDING: device check with MIN_SUPPORTED_APP_VERSION=9.0.0 on the W4-B2 / W5-B1 run (Văn Bảo) --> |

## 4. End-to-end scenario results (T01–T15)

Devices, Android versions and network conditions are recorded with each run (Section 12.3), following the runbook in `docs/testing/device-run-runbook.md` (#155).

| Device | Model | Android version | Network |
|---|---|---|---|
| A | TBD (W4-B2 / W5-B1 device run) | TBD | TBD |
| B | TBD (W4-B2 / W5-B1 device run) | TBD | TBD |

"Automated support" names the automated tests that prove the server side of each scenario today; *(not on `main` yet)* means the tests are not merged and count once they merge. The device run proves the whole scenario. A dash means no automated test exists.

| ID | Scenario | Expected result | Automated support | Staging (W4-B2) | Production `v1.0.0` (W5-B1) | Evidence |
|---|---|---|---|---|---|---|
| T01 | B joins through the QR | Right family; replayed token creates no duplicate | Invite creation (`family.e2e-spec.ts`). Claim: `invite-claim.e2e-spec.ts` *(not on `main` yet)* <!-- PENDING: invite claim (Ngọc Anh, #19) -->: a typed code joins, the same user's replay gets `200` with no second membership, five users racing one code give one `201`. Join-by-code screen: `JoinFamilyViewModelTest` *(not on `main` yet)* <!-- PENDING: join a family by typed code (Ngọc Anh, #19) -->. QR invite and scan *(not on `main` yet)* <!-- PENDING: QR invite and scan (Ngọc Anh, #19) -->: `InviteViewModelTest` (Owner gets a QR of `https://<host>/join#<code>` that decodes back to the payload, renewal at expiry, a non-owner never creates an invite) and `JoinFamilyViewModelTest` (a scanned join link claims the canonical token; 18 foreign payloads are rejected without a server call). | TBD (W4-B2 / W5-B1 device run) | TBD (W4-B2 / W5-B1 device run) | TBD |
| T02 | Foreground share, B opens the map | Only the permitted location, with time and accuracy | `family.e2e-spec.ts` "withholds location fields after the share expires and refuses outsider reads"; route-coverage suite. App: `FamilyMapRepositoryImplTest` *(not on `main` yet)* <!-- PENDING: family map from the locations API (Huy, #22) --> (badge from the server's `freshness`, low accuracy only from `accuracyLow`, no marker for `SHARING_OFF`); `ShareLocationViewModelTest` *(not on `main` yet)* <!-- PENDING: start and stop sharing (Huy, #21); share recipients (Huy, #23) --> (one fix, then the share and one sample; a retry resends the same `commandId` and recipients); `ShareUpdateLoopTest` *(not on `main` yet)* <!-- PENDING: repeated foreground location updates (Huy, #21) --> (a new fix every 30 s in the foreground, skip with no new fix, back-off to 90 s, stop on Stop, expiry or `410`) | TBD (W4-B2 / W5-B1 device run) | TBD (W4-B2 / W5-B1 device run) | TBD |
| T03 | A stops sharing | Server rejects access after the stop | `idempotency.e2e-spec.ts` "stops a share once and answers 204 to every retry"; `stop-share.use-case.spec.ts`. App: `SharingStatusViewModelTest`, `ShareSessionRepositoryImplTest` *(not on `main` yet)* <!-- PENDING: start and stop sharing (Huy, #21) --> (Stop ends the share, a failed Stop keeps the bar, the bar comes back after process death, sign-out stops then clears, no second share) | TBD (W4-B2 / W5-B1 device run) | TBD (W4-B2 / W5-B1 device run) | TBD |
| T04 | A revokes location permission | No GPS; chat and Moments still work | `LocationAccessTest`, `HomeViewModelTest` *(not on `main` yet)* <!-- PENDING: location permission recovery (Huy, #50) -->: a revoke cancels the in-flight fix and requests nothing more, a re-grant resumes without a tap, Location off pauses. Stop on revoke: `HomeViewModelTest` *(not on `main` yet)* <!-- PENDING: share reconcile and stop on location loss (Huy, #50) -->: a revoke or Location off calls Stop on the active share even with the map's location off and never resumes it, a failed Stop is retried on the next change, approximate or offline keep the share. | TBD (W4-B2 / W5-B1 device run) | TBD (W4-B2 / W5-B1 device run) | TBD |
| T05 | A offline for 5 minutes | B does not show the marker as live; A reads cache | `location-freshness.spec.ts` (`STALE` after 2 minutes, from the server's `received_at`). App: a failed map refresh drops Live to Last seen (`FamilyMapViewModelTest`, *(not on `main` yet)* <!-- PENDING: family map from the locations API (Huy, #22) -->); offline read-through from Room (`ChatRepositoryImplTest`, *(not on `main` yet)* <!-- PENDING: Room offline cache (Huy, #38) -->); offline banner and a marker over 2 minutes old never Live (`OfflineBannerTest`, `FamilyMapViewModelTest`, *(not on `main` yet)* <!-- PENDING: offline banner and delivery chips (Huy, #41) -->; both owner Huy) | TBD (W4-B2 / W5-B1 device run) | TBD (W4-B2 / W5-B1 device run) | TBD |
| T06 | Network restored | Outbox retried, no duplicate | Server side: chat T13 and race tests, share and sample idempotency. App: `OutboxTest`, `OutboxWorkerTest`, `ChatThreadViewModelTest` *(not on `main` yet)* <!-- PENDING: chat outbox (Huy, #39) -->: an offline message stays pending and goes out once with the same `clientMessageId`, a `SENDING` row left by a killed process is resent with the same key, a final 4xx is never resent. Only chat uses the outbox. | TBD (W4-B2 / W5-B1 device run) | TBD (W4-B2 / W5-B1 device run) | TBD |
| T07 | Manual check-in | Timeline shows `MANUAL` and verified state | `checkins.e2e-spec.ts` *(not on `main` yet)* <!-- PENDING: check-in API (Tuấn Anh, #45); check-in timeline API (Tuấn Anh, #45) -->: a forged `verification` is ignored and the check-in is `UNVERIFIED`, a good fix is `VERIFIED`, three retries give one row and one notification, five double taps give one row, the timeline shows `MANUAL` and the label. App: `PlacesViewModelTest`, `CheckinTimelineViewModelTest`, `PlacesDtoTest` *(not on `main` yet)* <!-- PENDING: places and check-in screens (Tuấn Anh, #44 #45) -->: the fix is sent only when location is allowed, the request never carries `source` or `verification`, an offline retry reuses its first `requestId`. | TBD (W4-B2 / W5-B1 device run) | TBD (W4-B2 / W5-B1 device run) | TBD |
| T08 | Photo post, B comments; outsider blocked | Right post and comment; outsider `404` | `moments.e2e-spec.ts` (photo with synthetic GPS EXIF posted with a place, downloaded without EXIF), `moment-comments.e2e-spec.ts` (Bob's comment on the right post), outsider `404` on every route *(not on `main` yet)* <!-- PENDING: private photo storage (Tuấn Anh, #32); post a moment (Tuấn Anh, #33); moments feed, detail, edit and delete (Tuấn Anh, #34); moment comments (Tuấn Anh, #35) -->. App: `FeedViewModelTest`, `CaptureViewModelTest`, `MomentDetailViewModelTest` *(not on `main` yet)* <!-- PENDING: moments screens (Huy, Tuấn Anh, Ngọc Anh, #33 #34 #35) -->: one `requestId` per post reused on retry, only missing photos re-uploaded, optimistic comments with rollback. | TBD (W4-B2 / W5-B1 device run) | TBD (W4-B2 / W5-B1 device run) | TBD |
| T09 | Coordinates in chat | Snapshot opens on map; no continuous tracking | `chat-message-types.e2e-spec.ts` "delivers a location snapshot to another member exactly as sent", "never changes a stored snapshot and never starts live tracking (T09)" (#150); `ChatThreadViewModelTest`, `ChatTimelineTest` (#162). Send button: `LocationSnapshotViewModelTest` *(not on `main` yet)* <!-- PENDING: location snapshot button in chat (Tuấn Anh, #42) -->: one fix then a preview, nothing sent before Send, a preview older than 2 minutes is not sent; a tapped card centers the map once. | TBD (W4-B2 / W5-B1 device run) | TBD (W4-B2 / W5-B1 device run) | TBD |
| T10 | B removed from family | No API access; cache cleared on reconnect | `family.e2e-spec.ts` "uses the current membership status with the same JWT"; chat inactive-member tests; `security-checklist.e2e-spec.ts` › SEC-09; hub eviction tests. Remove member: `family-membership.e2e-spec.ts` T10 *(not on `main` yet)* <!-- PENDING: leave, transfer and remove member with revocation (Ngọc Anh, #30) -->: share `STOPPED`, recipient row gone, DM `left_at` set, `404` on family, members, locations, chats and inbox, old share id `410`, no hint on the removed member's socket. App cache: a `404` on members deletes that family's cached members, chats, messages and cursors (`ChatRepositoryImplTest`, *(not on `main` yet)* <!-- PENDING: Room offline cache (Huy, #38) -->). Members screen: Owner's "Remove" and "Make owner", anyone's "Leave family" with the Owner-transfer rule; after a leave, or a `404` that means no longer a member, the app drops that family's local data (`FamilyMembersViewModelTest`, `FamilyRepositoryImplTest`, *(not on `main` yet)* <!-- PENDING: members screen: leave, transfer, remove (Ngọc Anh, #30); create a family and members screen (Ngọc Anh, #18) -->). | TBD (W4-B2 / W5-B1 device run) | TBD (W4-B2 / W5-B1 device run) | TBD |
| T11 | B logs in on another device | A stopped share is not turned on again | `share-session.spec.ts` (a revoked or expired session is never active again); `stop-share.use-case.spec.ts`. App: the saved share is dropped on restore when expired or owned by another profile, and the app never restarts a share by itself (`ShareSessionRepositoryImplTest`, *(not on `main` yet)* <!-- PENDING: start and stop sharing (Huy, #21) -->). Backend: `GET /v1/shares?owner=me&active=true` lists only the caller's `ACTIVE`, unexpired shares; `my-shares.e2e-spec.ts` checks that a stopped share is not listed for a new device, and that another member or family sees none of them *(not on `main` yet)* <!-- PENDING: list my active shares API (Huy, Tuấn Anh, #50) -->. App reconcile on sign-in and start: a saved share the server does not list is dropped without Stop or re-create, a running server share is adopted so it can be stopped, stale answers lose to a newer start or stop (`ShareSessionRepositoryImplTest`, *(not on `main` yet)* <!-- PENDING: share reconcile and stop on location loss (Huy, #50); share recipients (Huy, #23) -->). | TBD (W4-B2 / W5-B1 device run) | TBD (W4-B2 / W5-B1 device run) | TBD |
| T12 | Guessed `family_id` | `403`/`404` | Route-coverage suite, guessed-id case on every sensitive route | TBD (W4-B2 / W5-B1 device run) | TBD (W4-B2 / W5-B1 device run) | TBD |
| T13 | Same `client_message_id` twice | One message | `chat.e2e-spec.ts` "stores one message for the same clientMessageId sent twice (T13)", "stores one row when duplicates race" | TBD (W4-B2 / W5-B1 device run) | TBD (W4-B2 / W5-B1 device run) | TBD |
| T14 | Very low accuracy fix | Shown as approximate; no "arrived" | `location-freshness.spec.ts` (`accuracyLow` above 100 m, never changes the status). App: "Low accuracy" only from the server flag (`FamilyMapRepositoryImplTest`, *(not on `main` yet)* <!-- PENDING: family map from the locations API (Huy, #22) -->) | TBD (W4-B2 / W5-B1 device run) | TBD (W4-B2 / W5-B1 device run) | TBD |
| T15 | A force-stopped during a share | Session expires server-side; B sees freshness | `family.e2e-spec.ts` "withholds location fields after the share expires …", "preserves the requested location share expiry …" (#97) | TBD (W4-B2 / W5-B1 device run) | TBD (W4-B2 / W5-B1 device run) | TBD |

Summary: TBD of 15 scenarios passed on staging and TBD of 15 on production. <!-- PENDING: device runs W4-B2 (#61) and W5-B1 (#64), Văn Bảo --> Failures and their fixes are listed below.

| ID | Observed problem | Cause | Fix (PR) | Re-run result |
|---|---|---|---|---|
| TBD | TBD (W4-B2 / W5-B1 device run) | TBD | TBD | TBD |

## 5. Discussion

The automated suites give strong evidence for authorization and idempotency, because they run on every pull request, against a real database, and have each been shown to fail when the rule is removed. They give weaker evidence for behaviour that depends on the operating system (background limits, permission dialogs, network changes), which is why T01–T15 are run by hand on real devices. All four defects the tests found were timing problems (a race on a unique index, a TCP reset, two clocks, two threads closing one socket), which is why the team treats a flaky test as a bug to explain, never as noise to retry. Latency is not claimed from the test suites; measured capture-to-render times are reported in the pervasive computing chapter (Tuấn Anh, W5-T2). <!-- PENDING: chapter title from Tuấn Anh's W5-T2, not written yet -->
