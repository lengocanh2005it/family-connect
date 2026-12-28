# Testing and Results

> W5-B2 (issue #66). Author: Văn Bảo. The chapter number is assigned when the report is compiled (W5-N1).
> The automated counts in Section 3.1 are from CI on `v1.0.0-rc9` (`6ce32a69`, 29 Dec 2026). The emulator runs are the ones recorded in SRS Section 12.4 (`docs/srs/12-test-plan.md`). Every PR cited here is merged, and every test named here exists on `main`.
> Not done as of 29 Dec 2026: the T01–T15 run on real phones (#61, #64), and the `oasdiff` rerun against the final `v1.0.0` spec (#62).

## 1. Goals

Testing in FamilyConnect has to answer three questions, in this order:

1. **Is the data private?** A user must never read or change the data of a family they do not belong to, and a revoked member must lose access at once (Section 12.2 of the SRS).
2. **Is the data correct under retries and races?** Mobile networks drop requests, so every create command is retried. A retry must never create a duplicate (T06, T13).
3. **Do the end-to-end scenarios work on phones?** The plan asks for the fifteen mandatory demos T01–T15 (Section 12.1) on at least two Android devices (Section 12.3). So far they were run on emulators only.

The first two are checked automatically on every pull request. The third needs people and devices and is reported in Section 4.

## 2. Test strategy

### 2.1 Test pyramid

```mermaid
flowchart TB
  M["Manual: T01–T15 on Android emulators<br/>(two real phones planned: #61, #64)"]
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
| Unit (Android) | `./gradlew testDebugUnitTest` (from `app/`) | Fake repositories, Turbine, OkHttp `MockWebServer` | ViewModel state transitions, the WebSocket client, DTO decoding |
| Contract | job `openapi-breaking` in `.github/workflows/api.yml`; `contracts/golden/` | OpenAPI of the PR and of its base; recorded API responses | No breaking change on `/v1`; the Kotlin DTOs decode what the API sends |
| Manual | T01–T15 | Android emulators; two real phones are planned | The user-visible scenarios |

The API follows Clean Architecture (Section 6.6 of the SRS). Because use cases depend only on ports, most rules are tested without a database. Constraints that only the database can guarantee (uniqueness under races, `CHECK` rules, timestamp triggers) are tested against real PostgreSQL, never against a mock.

### 2.2 Unit tests with in-memory fakes

Each use case receives in-memory implementations of its repository and policy ports and a fixed `Clock`. Examples are `chat.use-cases.spec.ts`, `realtime-hub.spec.ts`, `notification.service.spec.ts`, `sync-cursor.spec.ts`, `location-freshness.spec.ts`, `share-session.spec.ts` and the auth use-case specs. A fixed clock makes expiry rules testable without waiting: `location-freshness.spec.ts` checks that a fix received exactly 2 minutes ago is `FRESH` and one received 2 minutes and 1 ms ago is `STALE`.

### 2.3 End-to-end tests on real PostgreSQL

A shared harness (`api/test/support/`, #234) gives every module the same tools:

- `startTestApp()` boots the application exactly like `main.ts` (Fastify, global configuration, WebSocket adapter) with a random `JWT_SECRET`.
- `resetDatabase()` truncates every table except `_prisma_migrations` **before every test**. Table names are read from `pg_tables`, so a new table is covered without editing the harness.
- Fixtures `createUser`, `createFamily` and `loginAs` (through the real login endpoint), and the assertion `expectOutsider404`, which checks the status **and** the body.

The suites share one database, so they run one at a time: both `api/test/jest-e2e.json` and `api/test/jest-integration.json` set `"maxWorkers": 1` (the integration one since #367, see Section 5). CI runs the same suites against a `postgres:16-alpine` service container (`.github/workflows/api.yml`).

### 2.4 Route-coverage security suite

A security test written by hand only covers the routes its author remembered. `api/test/route-security.e2e-spec.ts` (#272) removes that dependency on memory:

1. It records every route the application **actually mounts**.
2. It compares the list with its `ROUTES` table: "has an entry for every registered route, and no stale entries". A new route that is missing from the table fails CI.
3. It checks that every versioned route is under `/v1` and that every non-public route answers `401` without a token.
4. Every Family route gets its own cases: the active Member or Owner gets through (a control); "hides Family A from a user of Family B"; "hides Family A from a Member who left it"; "answers a guessed id with the same 404".
5. Routes that act only on the caller (own Profile, own inbox) are `exempt` with a written reason.

The control case matters: without it, a typo in the path would also return `404`, and the outsider test would pass while testing nothing. `docs/testing/route-authorization.md` (W4-N2, #58) is the readable copy of the same table, with every route against every role.

On top of the suite, `docs/testing/security-checklist.md` (#284) maps every line of SRS Section 12.2 to the tests that prove it (`SEC-01` to `SEC-21`, Section 3.2). `security-checklist-doc.e2e-spec.ts` fails CI when a line has no row, the rows are out of order, a named file does not exist or a named test is not declared in its file. When this check was first written, it caught three test names copied wrong.

### 2.5 "A security test must be able to fail"

A passing security test proves nothing unless it is known to fail when the rule is missing. The team rule (`AGENTS.md`) is that the author, and then a reviewer, removes the check once and confirms the test goes red. The table lists the author's runs, taken from the PR bodies (also in `docs/modules/chat-realtime.md`, Section 6.3).

| PR | Rule removed on purpose | Tests that went red |
|---|---|---|
| #236 | The `FamilyAccessPolicy` call in `ConversationAccessPolicy` | Outsider and inactive-member e2e tests |
| #238 | `skipDuplicates: false` in `insertMessageOnce` | The three idempotency tests |
| #274 | The conversation-member check in `ConversationAccessPolicy` | 3 DM e2e tests and the WebSocket DM test |
| #279 | The owner check in `StartShareUseCase` | The outsider test (the race test was red, `500`, before the repository fix) |
| #317 | The access check in `SyncMessagesUseCase`; the DM member check | 4 and 2 sync tests |
| #322 | Logout does not announce; the gateway ignores the announcement; no session check after registering | 2 unit and e2e tests, 5 tests, 1 test |
| #328 | Help sent as `GROUP_MESSAGES`; the inbox active-member filter removed | 1 unit and 2 e2e tests |
| #330 | `requireUnique` removed in `saved-places.service.ts` | The race test got `[201, 201, 201, 201]` |

The reviewer's re-run is still owed for these PRs (`AGENTS.md`, Security). The harness applies the same idea to itself: `harness.e2e-spec.ts` › "fails expectOutsider404 when the response leaks the resource".

### 2.6 Idempotency tests

`docs/contracts/idempotency.md` (#279, #330) lists every write route with its key, what a replay returns, what a changed body returns and the test that sends the key twice. The rule is a client-chosen key stored under a unique constraint and scoped to its owner; the server uses `INSERT … ON CONFLICT DO NOTHING` followed by a read. Tests fire identical requests in parallel and count the rows: T13 for chat messages (`chat.e2e-spec.ts` › "stores one row when duplicates race (T13)"), `commandId` for location shares (`idempotency.e2e-spec.ts` › "stores one share when the same commandId races"), `requestId` for families and moments. The same key with a different body is a client bug and returns `409`: `CLIENT_MESSAGE_ID_REUSED` for messages, `COMMAND_ID_CONFLICT` for shares (#283, `location-share-replay.e2e-spec.ts`), `REQUEST_ID_CONFLICT` for families. Comments got their key in #356.

The audit found a real defect: with the `@prisma/adapter-pg` driver adapter, Prisma 7 does not set `meta.target` on a unique violation, so concurrent `POST /v1/shares` with the same key returned `[201, 500, 500, 500]`. The fix (#279) accepts both error shapes. The same shape later hid a family membership race (#313, fixed in #326). #283 closed the remaining share gaps: a changed body on replay gets `409`, a replay after losing membership gets the outsider `404` ("gives the outsider 404 to a replay after the caller left the Family"), and a malformed share id on stop gets `400`.

### 2.7 Contract compatibility

The Android app decodes responses into Kotlin DTOs that must match the OpenAPI contract. Two checks run on every PR:

- **`oasdiff breaking` (#278).** The `openapi-breaking` job exports the OpenAPI document of the PR and of its base and runs `oasdiff breaking --fail-on ERR`. Removing a required response field or a path fails the check. `api/oasdiff-severity-levels.txt` lowers one check, a new response enum value, to a warning, because Section 6.7 lists it as non-breaking and the app decodes unknown message types as a placeholder.
- **Golden responses (#281).** `golden.e2e-spec.ts` writes the real response of every endpoint the app calls, plus the error envelopes, to `contracts/golden/` (40 files on `main`, volatile ids and times normalised). On Android, `GoldenContractTest` decodes each file with the production DTO and checks that every DTO property exists in the JSON, so a renamed optional field cannot decode silently to `null`. A file with no producer or no DTO mapping fails.

A release-day comparison against the previous release's spec is not automated. It was run by hand for the results (Section 3.1) and is rerun against `v1.0.0` (#62).

The WebSocket contract cannot be expressed in OpenAPI; it is documented in `docs/contracts/realtime-hints.md`, and clients ignore unknown events and fields.

### 2.8 Android tests

Screens follow one template (ViewModel, `StateFlow`, sealed UI state). Each ViewModel with logic has a JVM unit test that uses a fake repository and Turbine to assert the sequence of emitted states. There are 28 ViewModel test files on `main`, among 94 unit test files in all. Non-ViewModel tests cover the realtime client against `MockWebServer` (`RealtimeClientTest`, `OkHttpRealtimeConnectorTest`, `ReconnectBackoffTest`), the chat merge logic (`ChatTimelineTest`), the Room outboxes (`RoomMessageOutboxTest`, `RoomMomentOutboxTest`), the session refresh (`AuthSessionTest`, `BearerAuthenticatorTest`) and the golden contracts (`GoldenContractTest`).

### 2.9 Case study: diagnosing a flaky test

Two e2e tests that send a body of about 1 MiB, larger than Fastify's `bodyLimit`, failed now and then: `family.e2e-spec.ts` › "maps HTTP parser failures to the Family Invite validation envelope", and its twin in `auth.e2e-spec.ts`.

- **Observation.** Failures were `TypeError: fetch failed` with cause `write EPIPE`, never a wrong status code.
- **Root cause.** Fastify rejects the request from its `Content-Length` before reading the body and closes the connection while the client is still uploading. The unread bytes make the server's kernel send a TCP reset, which can reach the client before the response. A real Android client uploading an oversized photo would see the same reset instead of the `400 VALIDATION_FAILED` envelope.
- **Fix (#249).** An `onSend` hook (`api/src/presentation/drain-rejected-body.ts`) drains the unread body, capped at 8 MiB or 5 s, before replying. The tests were not changed.
- **Evidence.** One Jest process running both tests, 50 times: 20 of 50 runs failed before the fix, 0 of 50 after.

The lesson is that a flaky test was a real product defect. Retrying or skipping the test would have hidden it. Two other flaky tests had the same shape (`docs/modules/chat-realtime.md`, Section 9):

- **Sync clock.** A sync test failed now and then on a laptop, never on CI. Rows were stamped by the API server's clock but compared with a cursor measured on the database clock, so a new row could fall behind a cursor already handed out and never reach that phone. `BEFORE INSERT` triggers now stamp `updated_at` with `clock_timestamp()` (migrations `20261211_family_members_updated_at`, `20261212_chat_messages_updated_at`, `20261212_sync_moments_notifications`).
- **WebSocket `4001` race.** In the first Android client (replaced before merge), `RealtimeClientTest` cases were flaky. Two OkHttp threads raced to finish the socket, so the client could treat a `4001` (token expired) as a network drop and reconnect with the expired token. The client on `main` (#302, `OkHttpRealtimeConnector`) reports the close code from `onClosing`, before anything else can finish the socket.

## 3. Automated test results

### 3.1 Counts

From the CI runs of `6ce32a69`, the commit of `v1.0.0-rc9`, on 29 Dec 2026. The API suites run against a fresh PostgreSQL 16 database:

| Check | Command | Result |
|---|---|---|
| Lint | `bun run lint` | Pass |
| Typecheck | `bun run typecheck` | Pass |
| API unit | `bun run test` | 51 suites, 496 tests, all pass |
| API integration | `bun run test:integration` | 6 suites, 27 tests, all pass (one worker at a time, #367) |
| API end-to-end | `bun run test:e2e` | 36 suites, 627 tests, all pass, including the route-coverage suite and the security checklist |
| Android unit | `./gradlew testDebugUnitTest` | 94 test files, 1198 tests, all pass |
| API compatibility | `oasdiff breaking` (v1.46.0), `v1.0.0-rc1` → `main`, with `api/oasdiff-severity-levels.txt`, on 22 Dec 2026 | No changes |

The Android total was counted from a local run at `55141091`, the last commit of #437; the only other change in `v1.0.0-rc9` (#438) edits the colours of the map style and no code or test. On that Windows machine 3 of the 1198 tests fail with a file-rename error in DataStore; the full suite passes in CI, which runs on Linux. The `oasdiff` row is a comparison of releases made by hand on 22 Dec. Later API changes were compared with their base branch in each pull request, and the comparison of releases is still to be repeated against the final `v1.0.0` spec (#62).

### 3.2 Security checklist (SRS Section 12.2)

From `docs/testing/security-checklist.md`, which CI keeps in step with Section 12.2. 14 lines are `covered`, 4 are `added` (the checklist PR #284 wrote their tests) and 3 are `partial`.

| ID | Requirement (Section 12.2, short) | Main tests | Status |
|---|---|---|---|
| SEC-01 | Auth use cases use fakes and a controlled clock | `auth.use-cases.spec.ts`, `own-profile.use-cases.spec.ts`, `auth-openapi.e2e-spec.ts` | Covered |
| SEC-02 | Concurrent refresh: one `200`, one `401` | `auth.e2e-spec.ts` | Covered |
| SEC-03 | Logout with a rotated token ends the session | `auth.e2e-spec.ts` (HTTP and WebSocket handshake both `401`) | Covered |
| SEC-04 | Minimum version on register and login only | `auth.e2e-spec.ts` | Covered |
| SEC-05 | Rate limits (W2-N7) | `rate-limiter.spec.ts`, `client-ip.spec.ts`, `rate-limit.e2e-spec.ts` | Covered |
| SEC-06 | Own Profile reads and updates only the caller | `auth.e2e-spec.ts` › Own Profile API | Covered |
| SEC-07 | Family A cannot read family B's moments, locations or messages | `route-security.e2e-spec.ts`, `moments.e2e-spec.ts`, `location-sharing.e2e-spec.ts`, `chat.e2e-spec.ts`, `chat-direct.e2e-spec.ts`, `realtime.e2e-spec.ts` | Covered |
| SEC-08 | No forged `sender_id` or share owner | `chat.e2e-spec.ts` › "ignores a forged sender and uses the caller from the token"; `location-sharing.e2e-spec.ts` | Covered |
| SEC-09 | A used invite gets `409`, an expired one `410` | `security-checklist.e2e-spec.ts`, `family.e2e-spec.ts` | Added |
| SEC-10 | The original claimant's retry gets `200` | `security-checklist.e2e-spec.ts`, `family.e2e-spec.ts` | Added |
| SEC-11 | An invite from another Family gets `409 ALREADY_IN_FAMILY` | `family.e2e-spec.ts`, `claim-family-invite.use-case.spec.ts` | Covered |
| SEC-12 | An inactive member can rejoin as `MEMBER` | `family.e2e-spec.ts`, `security-checklist.e2e-spec.ts` | Added |
| SEC-13 | A revoked member cannot read new locations, even with the old `share_id` | `location-sharing.e2e-spec.ts`, `location.e2e-spec.ts`, `route-security.e2e-spec.ts`, `chat-location.e2e-spec.ts` | Covered |
| SEC-14 | Private media, no public URL | `moments.e2e-spec.ts`, `media.use-cases.spec.ts`, storage adapter specs | Partial: that the Azure Blob container is private (#277) is deploy configuration, not tested |
| SEC-15 | The same idempotency key creates no duplicate | `chat.e2e-spec.ts` (T13), `chat-schema.integration-spec.ts`, `location-sharing.e2e-spec.ts`, `moments.e2e-spec.ts`, `family.e2e-spec.ts` | Covered |
| SEC-16 | Concurrent family creates with one request id | `family.e2e-spec.ts` | Covered |
| SEC-17 | Two request ids from one Profile create one Family | `security-checklist.e2e-spec.ts`, `family.e2e-spec.ts` | Added |
| SEC-18 | Family reads use active memberships only | `family.e2e-spec.ts` | Covered |
| SEC-19 | Android create and join retries (W2-N3) | `CreateGroupViewModelTest`, `FamilyDirectoryViewModelTest`, `FamilyInviteViewModelTest` | Partial: hiding Create and Join is decided in `FamilyDirectoryScreen.kt`, not a ViewModel |
| SEC-20 | Backward compatibility | `openapi-breaking` job; `golden.e2e-spec.ts`; `GoldenContractTest` | Covered |
| SEC-21 | A build below the minimum gets `426`; cached data stays readable | `app-version.e2e-spec.ts`, `foundation.e2e-spec.ts`, `LocationSharingControllerTest` | Partial: no automated test yet shows the cached data staying readable |

The SEC-21 row in the checklist still says it "waits for #54 and #38". Both issues are now closed, but no test proving the cached-data half has been added to the row, so this chapter keeps it partial. The emulator run did not check it either.

## 4. End-to-end scenario results (T01–T15)

Devices, Android versions and network conditions are recorded with each run (Section 12.3), following `docs/testing/device-run-runbook.md`.

| Run | Devices | Android | Network | Build |
|---|---|---|---|---|
| Emulator, 22 Dec 2026 | Two `medium_phone` emulators | API 36 | Emulator network to a local API and database | Debug build of `main` |
| Emulator, 25 Dec 2026 | Three `medium_phone` emulators | API 36 | Emulator network to the production API | Release APK `v1.0.0-rc7` |
| Real phones | Not run as of 29 Dec 2026 (#61, #64) | — | — | — |

Accounts in the emulator run: A (Alice, Owner) and B (Bob, Member) in one Family, plus an outsider C (Carol) in another Family. All accounts are synthetic, and locations were set with `adb emu geo fix`. The emulator run does not cover real hardware, real mobile networks or staging.

"Automated support" names tests on `main` that prove the server or ViewModel side of each scenario. The manual run proves the whole scenario.

| ID | Scenario | Expected result | Automated support | Emulator (22 Dec) |
|---|---|---|---|---|
| T01 | B joins through the QR | Right family; replayed token creates no duplicate | `family.e2e-spec.ts` › "joins with a Family Invite Token and returns the same Family on retry", "lets only one Profile join when they claim the same Family Invite concurrently"; `FamilyInviteViewModelTest`, `InviteTokenParserTest` | Pass (manual entry). B typed the code in lowercase without dashes, saw the Family name and inviter, and joined; A then saw B as Member. The QR scan was not tested: the emulator has no camera scene for it. |
| T02 | Foreground share, B opens the map | Only the permitted location, with time and accuracy | `location-sharing.e2e-spec.ts` › "T02/T03: shares a fresh sample with A2 only, then stops idempotently"; `FamilyMapViewModelTest`, `ShareLocationViewModelTest` | Pass. B's map shows A's marker: "Updated just now · Live · ±5 m". |
| T03 | A stops sharing | Server rejects access after the stop | `location-sharing.e2e-spec.ts` › "T02/T03: …", "T03: immediately hides A1 from A3 after PATCH removes A3"; `stop-share.use-case.spec.ts` | Pass. B shows 0 live; `GET /families/{id}/locations` returns `STOPPED` and `SHARING_OFF` with null `lat` and `lon`. |
| T04 | A revokes location permission | No GPS; chat and Moments still work | `HomeViewModelTest`, `LocationSharingControllerTest` | Pass. The app restarted without a crash, stored no new samples, and chat and the feed kept working. |
| T05 | A offline for 5 minutes | B does not show the marker as live; A reads cache | `location-freshness.spec.ts` › "returns STALE when receivedAt is 2 minutes and 1 ms ago (boundary: just crossed)"; `MemberFreshnessTest`, `OfflineBannerViewModelTest`, `RoomDraftStoreTest` | Pass. B went from Live to "Updated 5 min ago · Last seen" within about 3 minutes. Offline, A read the cached feed and kept an unsent draft across an app restart. |
| T06 | Network restored | Outbox retried, no duplicate | `chat.e2e-spec.ts` › "stores one row when duplicates race (T13)"; `RoomMessageOutboxTest` | Pass. The message sent offline showed "Waiting to send" and was delivered about 5 s after the network returned, exactly once. |
| T07 | Manual check-in | Timeline shows `MANUAL` and verified state | `location-saved-places.e2e-spec.ts` › "records MANUAL IN and OUT, computes verification, and pages the timeline"; `CheckInViewModelTest`, `PlacesViewModelTest` | Pass. A's and B's timelines show "IN · MANUAL · UNVERIFIED" for a place about 5 km away. |
| T08 | Photo post, B comments; outsider blocked | Right post and comment; outsider `404` | `moments.e2e-spec.ts` › "completes T08 post flow: A1 uploads photo + place tag, A2 reads feed, downloads photo, and comments", "enforces outsider 404 across all family, media, moment, and comment endpoints and 403 for non-author member edits"; `CaptureViewModelTest`, `MomentDetailViewModelTest` | Pass. B saw the post and commented; the outsider got `404` on the moments, comments, photo and comment `POST`. |
| T09 | Coordinates in chat | Snapshot opens on map; no continuous tracking | `chat-location.e2e-spec.ts` › "delivers the snapshot to the family exactly as sent", "never changes a stored snapshot when the same message is resent"; `ChatTimelineTest` | Pass. B opened the snapshot map; no share was started. |
| T10 | B removed from family | No API access; cache cleared on reconnect | `family-lifecycle.e2e-spec.ts` › "owner remove revokes the member; guards protect owner, self, inactive and outsider targets"; `route-security.e2e-spec.ts` › "hides Family A from a Member who left it"; `FamilyDirectoryViewModelTest` | Pass. B's next requests for locations, moments and messages got `404`, and B's app shows no Family. |
| T11 | B logs in on another device | A stopped share is not turned on again | `share-session.spec.ts` › "is inactive when revoked even if not yet expired"; `ShareRecoveryTest`, `LocalActiveShareStoreTest` | Pass. After a fresh install (app data cleared), the old share stays `STOPPED` and the app offers "Share my location". |
| T12 | Guessed `family_id` | `403`/`404` | `route-security.e2e-spec.ts` › "answers a guessed id with the same 404" on every Family route | Pass. The outsider got `404` on 11 Family-scoped reads and writes and on a random `familyId`; B got `200` on the same reads. |
| T13 | Same `client_message_id` twice | One message | `chat.e2e-spec.ts` › "stores one message for the same clientMessageId sent twice (T13)", "stores one row when duplicates race (T13)" | Pass. Sent twice, then 3 times in parallel; each case stored one message. |
| T14 | Very low accuracy fix | Shown as approximate; no "arrived" | `location-sharing.e2e-spec.ts` › "T14: returns ACCURACY_LOW alongside FRESH for a recent fix over 100 m"; `MemberPinAccuracyTest` | Pass (API-injected fix). B shows "±1500 m · Low accuracy"; a check-in with ±1500 m is `UNVERIFIED`, with ±20 m `VERIFIED`. The emulator cannot set accuracy, so the sample was sent with `PUT /v1/shares/{id}/location`. |
| T15 | A force-stopped during a share | Session expires server-side; B sees freshness | `location-sharing.e2e-spec.ts` › "T15: rejects writes and hides the sample at expiry without a stop signal" | Pass. B shows "Updated 4 min ago · Last seen", and the share became `SHARING_OFF` at its `expiresAt`. The uninstall variant was not tested. |

Summary: 15 of 15 scenarios passed on the emulators, three of them partially (T01 without the QR scan, T14 with an API-injected fix, T15 without the uninstall variant). **No scenario has a recorded result on a real phone.**

A second emulator run on 25 Dec 2026 used the release APK `v1.0.0-rc7` and the production API, and all 15 scenarios passed (SRS Section 12.4.3). It also covered the QR scan and the uninstall variant that the first run left out. T14 still used an API-injected fix. It found two defects: a check-in at the place is saved as "Not verified" when the GPS needs more than 2 seconds (#430), and a direct message conversation does not open offline after an app restart (#431). Both are fixed since `v1.0.0-rc8`: the check-in waits up to 7 seconds for the GPS (#434), and the conversation opens from the cache (#433).

Problems found during the emulator run. Neither breaks a scenario.

| Issue | Observed problem | Status |
|---|---|---|
| #365 | The Help screen keeps saying "Waiting" after a queued request is delivered (first seen in the #256 run) | Fixed, closed |
| #369 | Placeholder text on sign-in, "In 0 minutes" comment times, Vietnamese labels on the chat icons | Fixed (#389, #411), closed; checked with `v1.0.0-rc5` on an emulator, not on a real phone |

## 5. Discussion

The automated suites give strong evidence for authorization and idempotency: they run on every pull request against a real database, and the author broke each rule once to see its test go red (Section 2.5). The reviewer's re-run is still owed for those PRs. The suites give weaker evidence for behaviour that depends on the operating system (background limits, permission dialogs, network changes). That is why T01–T15 are run by hand. The emulator run passed all fifteen, but emulators fake the camera, GPS accuracy and the network, so three cases were only partly tested in the first run. The run on real phones (#61) has not been done, so this report makes no claim about real hardware, real mobile networks or the changes that phone makers make to Android.

Every defect the tests found was a timing problem: a race on a unique index (#279), a TCP reset (#249), two clocks (Section 2.9) and two threads closing one socket (#302). That is why the team treats a flaky test as a bug to explain, never as noise to retry.

The test setup itself had the same kind of fault. The integration suites share one database and clear its tables between tests. On an 8-core machine, Jest ran them in parallel workers, the suites wiped each other's rows, and 13 to 15 of the 27 tests failed, a different set each run. CI stayed green only because its runner happened to use one worker. #367 set `"maxWorkers": 1`, and all 27 pass locally. A green CI is not the same as a correct test setup.

Latency is not claimed from the test suites, and no capture-to-render measurement has been made yet. Section 12.3 of the SRS defines these goals but does not prove them.
