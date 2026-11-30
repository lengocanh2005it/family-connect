# Testing and Results

> Draft for W5-B2 (issue #66). Author: Văn Bảo. The chapter number is assigned when the report is compiled (W5-N1).
> Every number or claim marked `<!-- VERIFY -->` must be re-checked against `main` and CI before submission.
> Cells marked `TBD (W4-B2 / W5-B1 device run)` are filled from the real-device runs.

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
  C["Static and contract: eslint boundaries, typecheck,<br/>oasdiff breaking"]
  M --> E --> I --> U
  U --- C
```

| Level | Command | Runs against | Purpose |
|---|---|---|---|
| Unit (API) | `bun run test` | In-memory fakes of every port, fixed `Clock` | Business rules of each use case, fast and deterministic |
| Integration (API) | `bun run test:integration` | PostgreSQL | Each database constraint holds, including under concurrency |
| End-to-end (API) | `bun run test:e2e` | Real `AppModule` on a random port, PostgreSQL 16 | HTTP and WebSocket behaviour, authorization, idempotency |
| Unit (Android) | `./gradlew :app:testDebugUnitTest` | Fake repositories, Turbine | ViewModel state transitions |
| Contract | `.github/workflows/api-contract.yml` | OpenAPI of the PR and of its base | No breaking change on `/v1` |
| Manual | T01–T15 | Two phones, staging then production | The user-visible scenarios |

The API follows Clean Architecture (Section 6.6 of the SRS). Because use cases depend only on ports, most rules are tested without a database. Constraints that only the database can guarantee (uniqueness under races, `CHECK` rules) are tested against real PostgreSQL, never against a mock.

### 2.2 Unit tests with in-memory fakes

Each use case receives in-memory implementations of its repository and policy ports and a fixed `Clock`. Examples are `chat.use-cases.spec.ts`, `direct-conversation.use-cases.spec.ts`, `realtime-hub.spec.ts`, `notification.service.spec.ts` and the auth use-case specs. A fixed clock makes expiry rules (share sessions, access tokens, invites) testable without waiting.

### 2.3 End-to-end tests on real PostgreSQL

A shared harness (`api/test/support/`, PR #111) gives every module the same tools:

- `startTestApp()` boots the application exactly like `main.ts` (Fastify, global configuration, WebSocket adapter) with a random `JWT_SECRET`.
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

### 2.5 "A security test must be able to fail"

A passing security test proves nothing unless it is known to fail when the rule is missing. The team rule (`AGENTS.md`) is that the author, and then a reviewer, removes the check once and confirms the test goes red.

| PR | Rule removed on purpose | Result |
|---|---|---|
| #114 | Membership filters in the family and location repositories; an unlisted route | Every sensitive route red at least once; registry test red |
| #122 | `FamilyAccessPolicy` call in `ConversationAccessPolicy` | Outsider and inactive-member tests red |
| #134 | Direct-message participant check | Third-member and left-participant tests red |
| #126 | Eviction guard in the real-time hub | 2 unit tests red |
| #128 | Socket disconnect on logout | e2e and unit test red |
| #116, #121 | `ACTIVE` filter and recipient scope of the inbox | Integration and e2e tests red |
| #142 | Family check in `ConversationAccessPolicy` (after integration) | 2 route-security cases red |

The harness applies the same idea to itself: `harness.e2e-spec.ts` checks that `expectOutsider404` fails when a response leaks the resource. <!-- VERIFY: list matches the merged PRs; add the reviewer's re-run for each -->

### 2.6 Idempotency tests

`docs/contracts/idempotency.md` (PR #117) lists every mutating endpoint with its natural key, scope, replay behaviour and the test that covers it. The rule is a client-chosen key stored under a unique constraint and scoped to its owner; the server uses `INSERT … ON CONFLICT DO NOTHING` followed by a read. Tests fire identical requests in parallel and count the rows (T13 for chat messages; `commandId` for location shares; `requestId` for family creation).

The audit found a real defect: with the `@prisma/adapter-pg` driver, Prisma 7 does not set `meta.target` on a unique violation, so concurrent `POST /v1/shares` with the same key returned `[201, 500, 500, 500]`. The fix and its test landed with the audit. <!-- VERIFY: #117 merged -->

### 2.7 Contract compatibility

The Android app decodes responses into Kotlin DTOs that must match the OpenAPI contract. On every pull request that touches `api/`, a workflow exports the OpenAPI document of the branch and of its base with the same script and runs `oasdiff breaking` (PR #118). Removing a required response field or a path fails the check. A deliberate break needs a new `/v2` route or the `breaking-change-approved` label from a reviewer who is not the author (SRS Section 6.7.8). The WebSocket contract cannot be expressed in OpenAPI; it is documented in `docs/contracts/realtime-hints.md`, and clients ignore unknown events and fields.

### 2.8 Android ViewModel tests

Screens follow one template (ViewModel, `StateFlow`, sealed UI state). Each ViewModel with logic has a JVM unit test that uses a fake repository and Turbine to assert the sequence of emitted states (for example `Loading` → `Content` or `Error`). Ten such test classes exist on `main`, including chat, messages, login, family map and share location. <!-- VERIFY: count and names on final main -->

### 2.9 Case study: diagnosing a flaky test

The e2e test "maps HTTP parser failures to the Family Invite validation envelope" failed about one run in ten. It sends a body of about 1 MiB, larger than Fastify's `bodyLimit`.

- **Observation.** Failures were `TypeError: fetch failed` with cause `write EPIPE` or `write ECONNRESET`, never a wrong status code.
- **Root cause.** Fastify rejects the request from its `Content-Length` before reading the body and closes the connection while the client is still uploading. The unread bytes make the server's kernel send a TCP reset, which can reach the client before the response. A real Android client uploading an oversized photo would see the same reset instead of the `400 VALIDATION_FAILED` envelope.
- **Fix.** An `onSend` hook drains the unread body (capped at 8 MiB or 5 s) before replying (PR #140). The test itself was not changed.
- **Evidence.** The test in a loop: 5 of 50 runs failed before, 0 of 50 after (twice). A tight loop: 15 of 300 failed before, 0 of 1000 after with every CPU core busy.

The lesson is that a flaky test was a real product defect. Retrying or skipping the test would have hidden it.

## 3. Automated test results

Counts as of 1 Dec 2026, from the integration branch of PR #142 (local run). **Update before submission** from the CI run of the final `main`. <!-- VERIFY -->

| Suite | Tests | Result |
|---|---|---|
| API unit | 173 <!-- VERIFY --> | Pass |
| API integration | 12 <!-- VERIFY --> | Pass |
| API end-to-end | 168 <!-- VERIFY --> | Pass |
| Android unit (ViewModels) | TBD <!-- VERIFY --> | TBD |
| `oasdiff breaking` against the previous release | — | TBD (W4-B4) <!-- VERIFY --> |

Security checklist of SRS Section 12.2, mapped to automated tests:

| Requirement (Section 12.2) | Covered by | Status |
|---|---|---|
| A member of family A cannot read family B's moments, location samples or messages | Route-coverage suite (#114, #142) | Locations and messages: covered. Moments: TBD <!-- VERIFY --> |
| No forged `sender_id` or share owner | `chat.e2e-spec.ts` "ignores a forged sender"; location use-case tests | Covered <!-- VERIFY --> |
| A used or expired QR cannot be claimed | Invite claim e2e (W2-N2) | TBD <!-- VERIFY --> |
| A revoked member cannot read new locations with an old `share_id` | Location e2e and route suite | TBD <!-- VERIFY --> |
| Private media storage, no public URL | Moments media tests | TBD <!-- VERIFY --> |
| Same `client_message_id`, `client_sample_id` or `requestId` creates no duplicate | Idempotency audit (#117), chat T13 | Covered |
| Concurrent refresh: one `200`, one `401`; logout ends the session and closes sockets | Auth e2e, `realtime-rooms.e2e-spec.ts` | Covered |
| Backward compatibility with `oasdiff` | `api-contract.yml` (#118) | Covered |
| Build below `MIN_SUPPORTED_APP_VERSION` gets `426` | Auth e2e | Covered <!-- VERIFY --> |

## 4. End-to-end scenario results (T01–T15)

Devices, Android versions and network conditions are recorded with each run (Section 12.3). <!-- VERIFY: fill device table -->

| Device | Model | Android version | Network |
|---|---|---|---|
| A | TBD (W4-B2 / W5-B1 device run) | TBD | TBD |
| B | TBD (W4-B2 / W5-B1 device run) | TBD | TBD |

| ID | Scenario | Expected result | Automated support | Staging (W4-B2) | Production `v1.0.0` (W5-B1) | Evidence |
|---|---|---|---|---|---|---|
| T01 | B joins through the QR | Right family; replayed token creates no duplicate | Invite claim e2e | TBD (W4-B2 / W5-B1 device run) | TBD (W4-B2 / W5-B1 device run) | TBD |
| T02 | Foreground share, B opens the map | Only the permitted location, with time and accuracy | Location e2e | TBD (W4-B2 / W5-B1 device run) | TBD (W4-B2 / W5-B1 device run) | TBD |
| T03 | A stops sharing | Server rejects access after the stop | `idempotency.e2e-spec.ts` stop tests | TBD (W4-B2 / W5-B1 device run) | TBD (W4-B2 / W5-B1 device run) | TBD |
| T04 | A revokes location permission | No GPS; chat and Moments still work | Android ViewModel tests | TBD (W4-B2 / W5-B1 device run) | TBD (W4-B2 / W5-B1 device run) | TBD |
| T05 | A offline for 5 minutes | B does not show the marker as live; A reads cache | Freshness unit tests | TBD (W4-B2 / W5-B1 device run) | TBD (W4-B2 / W5-B1 device run) | TBD |
| T06 | Network restored | Outbox retried, no duplicate | Idempotency e2e | TBD (W4-B2 / W5-B1 device run) | TBD (W4-B2 / W5-B1 device run) | TBD |
| T07 | Manual check-in | Timeline shows `MANUAL` and verified state | Check-in tests | TBD (W4-B2 / W5-B1 device run) | TBD (W4-B2 / W5-B1 device run) | TBD |
| T08 | Photo post, B comments; outsider blocked | Right post and comment; outsider `404` | Route-coverage suite | TBD (W4-B2 / W5-B1 device run) | TBD (W4-B2 / W5-B1 device run) | TBD |
| T09 | Coordinates in chat | Snapshot opens on map; no continuous tracking | — (F18 not built) <!-- VERIFY --> | TBD (W4-B2 / W5-B1 device run) | TBD (W4-B2 / W5-B1 device run) | TBD |
| T10 | B removed from family | No API access; cache cleared on reconnect | Inactive-member e2e, hub eviction tests | TBD (W4-B2 / W5-B1 device run) | TBD (W4-B2 / W5-B1 device run) | TBD |
| T11 | B logs in on another device | A stopped share is not turned on again | Share state tests | TBD (W4-B2 / W5-B1 device run) | TBD (W4-B2 / W5-B1 device run) | TBD |
| T12 | Guessed `family_id` | `403`/`404` | Route-coverage suite (guessed id case) | TBD (W4-B2 / W5-B1 device run) | TBD (W4-B2 / W5-B1 device run) | TBD |
| T13 | Same `client_message_id` twice | One message | `chat.e2e-spec.ts` T13 and race test | TBD (W4-B2 / W5-B1 device run) | TBD (W4-B2 / W5-B1 device run) | TBD |
| T14 | Very low accuracy fix | Shown as approximate; no "arrived" | Freshness unit tests | TBD (W4-B2 / W5-B1 device run) | TBD (W4-B2 / W5-B1 device run) | TBD |
| T15 | A force-stopped during a share | Session expires server-side; B sees freshness | Share expiry tests (#97) | TBD (W4-B2 / W5-B1 device run) | TBD (W4-B2 / W5-B1 device run) | TBD |

<!-- VERIFY: the "Automated support" column against the final test names -->

Summary: TBD of 15 scenarios passed on staging and TBD of 15 on production. <!-- VERIFY --> Failures and their fixes are listed below.

| ID | Observed problem | Cause | Fix (PR) | Re-run result |
|---|---|---|---|---|
| TBD | TBD (W4-B2 / W5-B1 device run) | TBD | TBD | TBD |

## 5. Discussion

The automated suites give strong evidence for authorization and idempotency, because they run on every pull request, against a real database, and have each been shown to fail when the rule is removed. They give weaker evidence for behaviour that depends on the operating system (background limits, permission dialogs, network changes), which is why T01–T15 are run by hand on real devices. Latency is not claimed from the test suites; measured capture-to-render times are reported in the pervasive computing chapter (Tuấn Anh, W5-T2). <!-- VERIFY: cross-reference title -->
