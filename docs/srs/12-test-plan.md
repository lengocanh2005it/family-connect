# 12. Test Plan and Acceptance Criteria

## 12.1. Mandatory end-to-end demos

| ID | Scenario | Expected result |
|---|---|---|
| T01 | Owner A creates a Family on one Android device. Profile B scans A's QR on a second device and taps **Join family**. Repeat with a new Family and manual entry. | Before inviting B, A sees one Owner in the member list. B opens the correct Family after confirming. After A refreshes, the roster shows B as a Member. |
| T02 | A shares a location while the app is in the foreground, B opens the map | B sees only the permitted location, with timestamp/accuracy |
| T03 | A taps Stop Sharing | After a refresh B can no longer view the active location; the server rejects access after the revoke |
| T04 | A revokes Location Permission | No GPS is collected; Chat/Moments still work |
| T05 | A loses the network for 5 minutes | B does not show the marker as live; A can read the cache/drafts |
| T06 | A restores the network | Valid outbox items are retried, with no duplicate messages |
| T07 | A checks in manually | The timeline shows `MANUAL` and the appropriate verified/unverified state |
| T08 | A posts a photo + place tag, B comments | B reads the right post and the right comment; a user from another family is blocked |
| T09 | A sends coordinates in the chat | B opens the snapshot on the map; no automatic continuous tracking |
| T10 | B is removed from the family | B has no API access after the revoke; reconnecting clears the relevant cached state |
| T11 | B logs in on another device | A previously stopped/expired share session is not turned on again |
| T12 | A client calls the API with a guessed different `family_id` | The API rejects the read/write (403/404) |
| T13 | Send the same `client_message_id` twice | Exactly one message on the server |
| T14 | Obtain a fix with very low accuracy | The UI shows it as approximate and does not conclude that the user arrived |
| T15 | App A is force-stopped / uninstalled during a share | No signal is promised; the session expires server-side, and B has clear freshness data |
| T16 | A Profile with an active Family tries to create another Family | `409 ALREADY_IN_FAMILY`; no Family, membership or request record is added |
| T17 | Two create requests with different request IDs race for one Profile | One succeeds; the other returns `409 ALREADY_IN_FAMILY`; exactly one active membership remains |
| T18 | A Profile with an active Family claims an invite from another Family | `409 ALREADY_IN_FAMILY`; the invite remains unused and all memberships remain unchanged |
| T19 | A Profile with only an inactive membership creates a Family or rejoins the old Family | Creation succeeds with a new request ID; rejoin succeeds as `MEMBER`, clears temporary status and consumes the invite |
| T20 | Two claims for different Families race for one Profile | One succeeds; the other returns `409 ALREADY_IN_FAMILY`; no partial Family or invite mutation is left by the loser |

## 12.2. Security tests

- Auth use-case unit tests use in-memory fakes and a controlled clock. HTTP and Swagger checks use the mounted Auth controllers.
- On real PostgreSQL, concurrent refreshes with the same token produce one `200` and one `401`. The replacement remains usable after the rejected retry.
- Logout with a rotated token ends its session, invalidates any credentials issued by a racing refresh, and is safe to retry. New protected HTTP requests and WebSocket handshakes reject those credentials while a separate Auth Session works.
- With `MIN_SUPPORTED_APP_VERSION` enabled, register and login enforce it. Refresh and logout still accept requests from an older build.
- W2-N7: unit tests verify fixed-window expiry, blocked retries, independent policy keys, IPv6 `/64` grouping, counting unblocked buckets when another policy blocks, multi-policy `Retry-After` and atomic same-process counting. E2e covers N+1 for each IP, normalized-email and Profile policy, isolation across identities, DTO failures counting against IP, trusted-proxy spoofing and forwarding only from configured IPs/CIDRs, claim idempotency after a lost response, and `429` with the ADR 0001 envelope and `Retry-After`. Swagger documents the throttled routes and configurable limits. The reviewer disables each policy in turn and confirms its corresponding test fails.
- With two Profiles signed in on real PostgreSQL, each session reads its own Profile in `GET /v1/me`. `PATCH /v1/me` changes only the caller's display name even if the body includes the other Profile's ID, and preserves both emails. Missing or invalid names return `400`. Missing or revoked credentials return `401` for both routes. Swagger generated from the mounted controller matches the Profile contract.

- A Member of group A cannot query group B's moments, location_samples or messages.
- A Member cannot forge the `sender_id` or the `owner_user_id` of a location share.
- A different Profile receives `409 INVITE_ALREADY_USED` when claiming a used token. An expired unused token returns `410 INVITE_UNAVAILABLE`. Both rejections leave Family Memberships unchanged.
- The original claimant with an active Family Membership receives `200` on retry with the same token, including after expiry, and the roster still contains one membership for that Profile.
- A Profile with an active Family receives `409 ALREADY_IN_FAMILY` when claiming an invite from another Family. The invite remains unused and the existing membership remains unchanged. The reviewer removes the active-membership guard and confirms this test fails.
- A Profile with an inactive membership can rejoin that Family through a new invite as `MEMBER`; the same transaction clears temporary status fields and marks the invite used. A Profile cannot reactivate that row while an active membership in another Family exists.
- A revoked member cannot read new locations through the endpoint, even while still holding the old `share_id`.
- Private media storage: photos cannot be accessed through a public URL that is not authorized.
- Retrying with the same `client_message_id`, `client_sample_id` or `requestId` creates no duplicate record.
- W1-N6 on real PostgreSQL: two concurrent creates with the same Profile and request ID produce `201` and `200` for one Family with one active OWNER membership. Different Profiles can use the same key independently. Changed names on an accessible retry return `409`. Retrying after dissolution or loss of membership returns `404` and creates no Family or membership.
- W1-N6 on real PostgreSQL: two concurrent creates with the same Profile and request ID produce `201` and `200` for one Family with one active OWNER membership. Two different request IDs for the same Profile produce one success and one `409 ALREADY_IN_FAMILY`. Different Profiles can use the same key independently. Changed names on an accessible retry return `409`. Retrying after dissolution or loss of membership returns `404` and creates no Family or membership.
- W1-N6 reads include only active memberships and return zero or one Family for the caller. The member list returns identical `404` responses for absent Families and outsiders. With the same access JWT, a caller sees `200` before their membership is deactivated and `404` afterwards. Swagger generated from the mounted controllers matches the updated family and invite contracts.
- W2-N3 Android ViewModel tests cover retrying creation with the same name and request ID after timeout and recreation, hiding Create and Join when the Family list is non-empty, refreshing after `409 ALREADY_IN_FAMILY`, clearing the roster when a refresh returns `404`, and targeting the open Family when creating an invite. Cover scan and manual entry using the same confirmation action, retry after a lost claim response, and opening the Family returned on `201` or `200`.
- Backward compatibility: `oasdiff breaking` against the previous release spec reports no breaking change on `/v1`; golden requests from the previous release are still accepted, and golden responses still decode in the Kotlin DTOs (Section 6.7).
- An app build below `MIN_SUPPORTED_APP_VERSION` receives `426` with `APP_UPDATE_REQUIRED`, and cached data stays readable.

## 12.3. Non-functional goals (defined so they can be measured; not yet proven)

- Demo on **at least 2 real Android devices**; check 1 device with a different Android version if available.
- Test on Wi-Fi and on a mobile network if conditions allow.
- Every P0/P1 flow has a video/log/screenshot test case.
- Network state, location permission, pending queue and errors are shown transparently.
- Do not guess a "1-second real-time" latency before benchmarking; measure capture/receive/render timestamps and report them.

## 12.4. Results (W4-B2, W4-B4)

### 12.4.1. Automated suites on `main` (22 Dec 2026)

Run locally on a fresh PostgreSQL 16 database, on `main` at `56e2649d`:
- **Lint and typecheck:** pass.
- **Unit tests:** 50 suites and 484 tests, all passing.
- **End-to-end tests:** 35 suites and 600 tests, all passing. These include the route-wide outsider suite and the security checklist.
- **Integration tests:** 6 suites and 27 tests, all passing. This holds once the suites run one at a time (#367). With several workers they wiped each other's rows; CI was not affected.

**API compatibility:**
- `oasdiff breaking` (v1.46.0) of `v1.0.0-rc1` against `main` reports no changes.
- It uses the same severity file as CI, `api/oasdiff-severity-levels.txt`.
- Rerun it against the final `v1.0.0` spec when #62 tags it.

**`v1.0.0-rc9` (`6ce32a69`, CI on 29 Dec 2026):** 51 unit suites and 496 tests, 36 end-to-end suites and 627 tests, 6 integration suites and 27 tests, and the Android unit tests (1198), all passing.

### 12.4.2. T01–T15 on two Android emulators (22 Dec 2026)

**Setup:**
- Two `medium_phone` emulators (API 36) running the debug build of `main`, against a local API and database.
- Profiles A (Alice, Owner) and B (Bob, Member), plus an outsider C (Carol) in another Family.
- All accounts are synthetic, and locations are set with `adb emu geo fix`.

**What this run does not cover:** real hardware, real networks and staging. The real-device column is empty because no run on real phones is recorded as of 29 Dec 2026 (#61, #64).

| ID | Emulator result | What was observed | Real devices |
|---|---|---|---|
| T01 | Pass (manual entry) | A created a Family and saw one Owner. A created a code. B typed it in lowercase without dashes, saw "Family: Test Family · Invited by Alice Test" with the expiry, and tapped **Join family**. After A tapped Refresh, B is listed as Member. QR scanning was not tried: there is no camera scene for it. | |
| T02 | Pass | A shared for 30 minutes with everyone. B's map shows A's marker: "Updated just now · Live · ±5 m". | |
| T03 | Pass | After A stopped, B shows 0 live. `GET /families/{id}/locations` for B returns `STOPPED` and `SHARING_OFF`, with `lat` and `lon` null. | |
| T04 | Pass | A's location permission was revoked. The app restarted without a crash, no new samples were stored, and chat and the feed kept working. "Get location" explains the permission and offers "Not now". | |
| T05 | Pass | A was offline (Wi-Fi and data off) for 5 minutes. B went from Live to "Updated 5 min ago · Last seen" within about 3 minutes. Offline, A read the cached feed and kept an unsent draft across an app restart. | |
| T06 | Pass | The message A sent offline showed "Waiting to send". It was delivered about 5 s after the network returned, exactly once, and A was Live again on B's map. | |
| T07 | Pass | A checked in manually at a saved place about 5 km away. A's and B's timelines show "IN · MANUAL · UNVERIFIED". | |
| T08 | Pass | A posted a camera photo with a place tag. B saw the post and commented. The outsider got `404` on the Family's moments, the comments, the photo media and `POST` comment. | |
| T09 | Pass | A sent the current location in the family chat. B opened the snapshot map ("Captured … ±5 m"). No share was started. | |
| T10 | Pass | A removed B (confirm: "Bob Test loses access to this Family immediately"). B's next requests to the Family's locations, moments, members and messages got `404`. Chat shows "You are not in a family yet". The map sheet and feed showed "Couldn't load…" until B's app restarted, then "No family yet"; no cached Family data was shown (#369). | |
| T11 | Pass | B shared and then stopped. B then signed in on a fresh install (app data cleared). The old share stays `STOPPED` and the app shows "Share my location". | |
| T12 | Pass | The outsider got `404` on 11 Family-scoped reads and writes, and on a random `familyId`. B got `200` on the same reads. | |
| T13 | Pass | The same `clientMessageId` was sent twice, then 3 times in parallel. Each case stored exactly one message. | |
| T14 | Pass (API-injected fix) | A ±1500 m sample shows "±1500 m · Low accuracy" on B. A check-in at the place's exact coordinates with ±1500 m is `UNVERIFIED`; with ±20 m it is `VERIFIED`. The emulator cannot set accuracy, so the sample was sent with `PUT /v1/shares/{id}/location`. | |
| T15 | Pass | A's app was force-stopped during a share. B shows "Updated 4 min ago · Last seen", and the share became `SHARING_OFF` on the server at its `expiresAt`. The uninstall variant was not run. | |

**Issues found in this run:**
- #365: the Help screen keeps saying "Waiting" after delivery. Found earlier in the #256 run.
- #369: placeholder text on sign-in, "In 0 minutes" comment times, Vietnamese labels on the chat icons, and "Couldn't load…" right after removal.

Both were fixed after this run (#365 is closed; #369 in #389 and #411, checked with `v1.0.0-rc5` on an Android 15 emulator on 24 Dec 2026, not on a real phone).

### 12.4.3. T01–T15 on Android emulators with `v1.0.0-rc7` (25 Dec 2026)

**Setup:**
- The signed release APK of `v1.0.0-rc7` against the production API.
- Three `medium_phone` emulators (API 36): phone A, phone B, and a third one for the QR scan, the second device of T11 and the uninstall variant of T15.
- Steps from `docs/testing/device-run-runbook.md`. All accounts are synthetic; locations are set with `adb emu geo fix`.

**These are emulator results, not real-device results.** The "Real devices" column of §12.4.2 stays empty: GPS accuracy, the camera, the network and background limits are simulated here.

| ID | Emulator result | What was observed |
|---|---|---|
| T01 | Pass | A created a Family and a code. One Member joined by typing it in lowercase without dashes. Another joined by **scanning the QR** with the in-app scanner; the emulator camera showed a screenshot of phone A's QR. Replaying a code by the same Member returned the same Family, a used code got `409`, a revoked one `410`, and an expired one `410`. |
| T02 | Pass | B saw "Updated just now · Live · ±5 m". A share with only one Member was invisible to the others, and the outsider got `404`. After moving 140 m the position followed. Battery: "63% at last update" (F25). |
| T03 | Pass | B saw "Stopped sharing · Sharing off", and the server returned no position. |
| T04 | Pass | No crash. The share became `STOPPED`; chat and the feed kept working. After allowing location again, the old share stayed off. The message "Location access is off, so sharing stopped." was not seen, because Android restarts the app when the permission is revoked. |
| T05 | Pass | B switched from "Live" to "Last seen" about 2 minutes after the last sample, and the age kept growing for 5 minutes. A read the cached chat and feed, and the group chat draft survived a restart. |
| T06 | Pass | Two queued messages were each delivered once, about 5 s after the network returned. A was "Live" again within about 35 s. |
| T07 | Pass, with a defect | Check-in and check-out appeared on both phones as "Manual". They were always "Not verified", even at the exact place (#430). |
| T08 | Pass | Photo, place, comment and reaction appeared on the other phone. The outsider got `404` on the feed, the photo and the comments; without a token, `401`. |
| T09 | Pass | The location card opened as a fixed snapshot, and no share was started. |
| T10 | Pass | The removed Member got `404` at once. The app showed no Family on the map, in the feed and in Messages. A message queued offline before the removal was dropped, not delivered. |
| T11 | Pass | Signing in on another device started no share. "Stop All Sharing and Sign Out" there also ended the share on the first phone. |
| T12 | Pass | The outsider got the same `404` for a real and a random Family id, on 7 reads and one write. |
| T13 | Pass | The same `clientMessageId` twice, and 3 times in parallel, stored one message each. A changed body got `409`. |
| T14 | Pass (API-injected fix) | A ±500 m sample showed "±500 m · Low accuracy" and no "arrived" text. |
| T15 | Pass | Both variants, **force stop and uninstall**: "Last seen" after 2 minutes, then "Sharing off" when the 5-minute share expired. No share started after reopening or reinstalling. |

**Flows A–E:** all pass except Flow D step 2 for direct messages (#431).

**Extra checks for `rc5` to `rc7`:** an update from `rc6` kept the session and the chats. The profile picture, its pin on the map, its `404` for the outsider, and the Vietnamese interface after a restart all worked. Opening the app offline after 16 minutes kept the session and showed the cached group chat.

**Issues found in this run:**
- #430 (P1): a check-in at the place is saved as "Not verified" when the GPS needs more than 2 seconds. Fixed in `v1.0.0-rc8`: the app waits up to 7 seconds (#434).
- #431 (P2): a direct message conversation does not open offline after an app restart. Nothing is lost. Fixed in `v1.0.0-rc8` (#433).

## 12.5. Replay experiment tests (F29 extension)

These tests cover the F29 extension in `04-specs-location.md`. They run in the `app` module `test` source set with no phone, network service or production data.

1. **Determinism:** the same fixture, config and seed run twice give byte-identical reports. With random loss enabled, a different seed changes the result.

2. **Known-error fixture `stationary-offset`:** setup: `durationMs` 300000; truth is one fixed point; an observation every 1000 ms at exactly 10 m from truth (`accuracyM` 5, `speedMps` 0); one network event `{"type":"delay","fromMs":0,"toMs":1000,"delayMs":2000}`; config with only the `fixed` policy. Hand check: sends at `t = 0, 30, ..., 300 s`, so `attempted` = 11 and `delivered` = 11. The first delivery is at 2 s, so `unknownSeconds` = 2, `gridPoints` = 301 and `knownPoints` = 299; `noUsableInformationSeconds` = 2 because gaps between deliveries are 30 s, below the 120 s freshness window. The held **Receiver View** sits at the 10 m offset, so position error median and P95 both equal 10 m (within 0.001 m). Capture age in seconds is `t mod 30` for `t` in 2..300 (age 0 at `t = 300`), giving median 15, P95 28 and max 29 (n = 299; median rank 150, P95 rank 285).

3. **Outage/delay:** use the `outage-delay` fixture. Assert specific properties, not the whole file: failed sends are counted; retry spacing is `min(interval, 30 s)`; `deliveredAt = sentAt + delay`; maximum capture age grows during the outage; `noUsableInformationSeconds` > 0; a sample older than `maxResendAgeMs` is discarded.

4. **Validation:** one test per rejection rule in the F29 extension (`04-specs-location.md`), each asserting the error names the field and the reason: non-finite or out-of-range coordinates, negative or non-finite `accuracyM`, negative or non-finite `speedMps`, `battery.pct` outside 0..100, non-strictly-increasing `tMs`, a `network` window with `toMs <= fromMs`, and negative `delayMs`.

5. **Reuse of the production policy:** the `adaptive` policy used in replay is the production class; a test fails if replay reimplements its thresholds. Sanity property only: a stationary observation stream makes `adaptive` send fewer times than `fixed`. No claim about battery.

6. **Remaining fixtures:** `stationary-jitter`, `steady-travel`, `stop-start`, `turn` and `missing-fixes` only need to run and produce a valid report. No golden file.

Every replay test must be able to fail: break the rule it checks once, for example loosen validation or bypass the production policy check, and confirm the test goes red, as required by `AGENTS.md`.

## 12.6. Movement estimator tests (F29 extension, issue #99)

JUnit4 tests in `MovementEstimatorTest` (app `test` source set), deterministic, synthetic coordinates and seeded PRNG noise; no phone, network or production data. Scenario tests use the 5 s observation cadence the app delivers.

1. **Entering `MOVING`:** a 1.4 m/s walk at 5 s cadence enters `MOVING` within 20 s (reason `SPEED_ABOVE_ENTER`).
2. **Stationary then drive:** 60 s stationary then 15 m/s (and 30 m/s) enters `MOVING` within 20 s of starting; reason never becomes `OUTLIERS`.
3. **Stopping:** 15 m/s and 30 m/s with OS speed, then stop (positions stop, OS speed 0), never report `OUTLIERS` and reach `STATIONARY` within 30 s; walk then stop with seeded position noise (sigma 2 m) and OS speed 0 reaches `STATIONARY` within 30 s of stopping (reason `SPEED_BELOW_EXIT`).
4. **Jitter and OS speed:** seeded jitter (sigma 4 m, accuracy 10 m, OS speed 0..0.4) never enters `MOVING` and settles `STATIONARY`; the same jitter with missing speed, and a clean walk with missing speed, never enter `MOVING`; missing speed with clean stationary positions reaches `STATIONARY`; OS speed 0.5 vetoes `MOVING`.
5. **Outliers:** the gate allows `reach = max(current, previous valid) * dt` metres of movement; a single 1000 m jump is rejected while walking and while driving at 15 m/s, keeping state and last accepted observation; three consecutive outliers reinitialise from the latest one with `UNKNOWN`/`OUTLIERS`, and the estimator enters `MOVING` again from the new position.
6. **Input boundary:** accuracy `> 100 m`, missing, negative or non-finite accuracy, out-of-range or non-finite coordinates, duplicates, out-of-order timestamps and non-finite speed are ignored without throwing; accuracy exactly 100 m is accepted.
7. **Gap and reset:** more than 30 s resets to `UNKNOWN`/`GAP` via `reading()` and via `observe()`; exactly 30 s is not a gap; `reset()` leaves no previous state and allows a new session at `elapsedMs = 0`.
8. **Longitude wrapping:** movement across the antimeridian stays in the local frame and enters `MOVING`.
9. **Frozen evaluation criteria (PR 2):** replay runs the same estimator on the 7 existing #98 fixtures downsampled to 5 s. Pass: `stationary-jitter` never enters `MOVING`; on `stop-start`, start is detected within 20 s and stop within 30 s. Tuning uses only new development fixtures; on failure fix with development fixtures only and record how many times evaluation was run. Numbers are frozen before the first evaluation run.
10. **Replay tool and development scenarios (PR 2):** `MovementReplay` feeds only the first observation in each 5 s window, uses `tMs` as `elapsedMs` and replay time as the injected clock, calls `reading()` once per second, and records `(tMs, state, reason)` changes; the JSON report is deterministic with no wall clock or absolute paths. Seeded in-code scenarios cover stationary jitter over 5 minutes (at most one change, into `STATIONARY`, never `MOVING`), stop-start walking, a vehicle, a single outlier and a short burst with recovery, a gap over 30 s (`UNKNOWN`/`GAP` then recovery), accuracy over 100 m with wild positions, and missing OS speed (never `MOVING`). Breaking the 5 s downsampling rule once makes `observationsAreDownsampledToFirstInEachFiveSecondWindow` fail.
11. **Evaluation result (PR 2):** `MovementEvaluationTest` runs the 7 #98 fixtures. Pass: `stationary-jitter` never enters `MOVING`; on `stop-start`, every moving interval from `truth` starts detected as `MOVING` within 20 s and the stop detected as `STATIONARY` within 30 s (observed at 15 s, 140 s and 255 s); the other 5 fixtures are reported only. Passed on the first run with parameters frozen at commit `7cdad18`; the `stationary-jitter` pass follows from the OS speed veto and does not test the filter. Fixtures are synthetic and say nothing about real devices.
12. **PR 3 integration:** `MovementTrackerTest` (fake source, virtual time) covers observations reaching `MOVING`, `UNKNOWN`/`GAP` after 35 s without fixes while moving, stop resetting and cancelling collection (`stopResetsAndCancelsCollection`), a late observation emitted directly through the cancelled first collector being ignored (`lateObservationFromACancelledCollectorIsIgnored`, also after a new share starts), stop while `run` is cancelled resetting and a new share starting fresh, expiry and sign-out resetting while `run` is not active, approximate permission never subscribing and reporting precise-needed, a mid-share downgrade resetting, and cancelling `run` unsubscribing without resetting. `ContextViewModelTest` checks movement status and observation age reach the UI state. Breaking the reset-on-share-end rule once makes `stopResetsAndCancelsCollection` and `expiryAndSignOutResetWhileRunIsNotActive` fail; replacing the collector guard with `if (true)` makes `lateObservationFromACancelledCollectorIsIgnored` fail. Context shows the "Movement (estimated)" row (Moving/Stationary/Unknown, reason plus observation age, "—" when not sharing), the interval card reads "Last GPS speed was high/low", and Copy log includes movement state, reason and observation age with no coordinates or uncertainty. The real-device check in `04-specs-location.md` has NOT been run.

Every test must be able to fail: break the rule it checks once and confirm the test goes red, as required by `AGENTS.md`.

## 12.7. Event-triggered update tests (F29 extension, issue #100)

JUnit4 tests in `EventUpdatePolicyTest` (app `test` source set), deterministic, synthetic coordinates; no phone, network or production data.

1. **Each rule:** one test per row of the decision table in `04-specs-location.md`, plus a test for each precedence that matters: `MAX_WAIT` before `LOW_BATTERY` and `POOR_ACCURACY`; `RETRY` before `FIRST_FIX`; `MIN_SPACING` before everything except `INVALID_FIX`.
2. **Boundaries:** each threshold just below, at and just above its value: 10 s and 15 s spacing with the 1 s tolerance, 90 s wait, 30 s retry age, 50 m and 100 m accuracy, 50 m distance and the sum of accuracies, 45 degrees (including across north), battery 15%.
3. **Turns:** one deviating course does not send, two in a row do; no course at low speed.
4. **Acknowledgement:** a failed send leaves the comparison point unchanged and the change is sent later; an acknowledged retry becomes the comparison point; `reset()` leaves nothing from the previous share.
5. **Missing data:** `UNKNOWN` to `MOVING` or `STATIONARY` never sends by itself; invalid input never throws and never sends.
6. **Course:** `MovementEstimatorTest` covers north, east, south and west, the 2 m/s limit, and no course while not `MOVING`.
7. **Replay of the policy (PR 2):** the `event` policy in `ReplayRunner` is deterministic; hand-checked cases cover a first fix at `t = 0`, a stationary journey (first fix and 90 s sends only), an outage (failed send, retry of the same sample before 30 s, a newer sample after it) and a lossy window (counted as acknowledged). The golden report of `fixed` stays byte-identical.
8. **Tuning (PR 2):** development scenarios are generated in code (seeded, synthetic). The test applies the tuning rule of `04-specs-location.md` to every candidate and fails if a candidate that meets the rule is not the configured value.
9. **Evaluation (PR 2):** `EventUpdateEvaluationTest` runs the three policies on the 7 #98 fixtures and asserts only the frozen safety criteria.
10. **Publication (PR 3):** `ObservationPublishTest` (fake repository, virtual time) covers: the published sample is the observation with its measured capture time; first sample of the share as comparison point; retry keeps id, capture time and `seq`; after 30 s a new observation takes the next `seq` and the old one is never sent; a failed send does not move the comparison point; stop, expiry, sign-out and a new share leave nothing pending and ignore a late observation; process restart sends the first usable fix once the spacing allows; the #47 loop is quiet while observations arrive and takes over after 30 s without them; the send log carries the policy reason.
11. **App and Context (PR 4):** `MovementTrackerTest` covers that an accepted observation is handed over once with its age, and that nothing is handed over after stop, for another share, or without precise location. `ForegroundShareUpdatesViewModelTest` covers a real send from an observation and the message when that send finds the share ended. `ContextViewModelTest` (fake source, Turbine) covers the event status reaching the UI state and the return to the interval when it is absent. `ObservationPublishTest` covers the status: latest decision, hold count, last send reason, absent after 30 s without observations and after the share ends.

Every test must be able to fail: break the rule it checks once and confirm the test goes red, as required by `AGENTS.md`.

## 12.8. Adaptive acquisition tests (F29 extension, issue #101)

JUnit4 tests in `AcquisitionPlannerTest` and `MovementEstimatorTest` (app `test` source set), deterministic, injected time, synthetic coordinates; no phone, network or production data. Replaying a dense recorded journey through a send policy (12.5, 12.7) uses a fixed observation stream. It says nothing about whether sparse acquisition notices movement.

1. **Transitions:** one test per row of the transition table in `04-specs-location.md`, asserting mode, reason and requested interval.
2. **Boundaries:** 60 s check, 20 s of accepted observations, 2 minutes of standing still, 90 s until the probe, 15 s probe, 0.5 m/s, 50 m and the sum of accuracies, battery 14% and 15%, each just below, at and just above its value.
3. **Pause conditions:** no pause before 2 minutes of `STATIONARY` without a hint, and a hint or lost state starts them again; no pause without a confirmed send, with a pending send, or when the 90 s are over; a newer confirmed send moves the probe.
4. **No endless fast cadence:** repeated hints or missing observations never keep the 5 s cadence for more than 60 s in one check, and `DEFAULT` does not start another one by itself.
5. **Low battery:** hints and state are ignored; without a confirmed send there is no pause; when the battery recovers the state rules apply again.
6. **Bad input:** unaccepted observations, missing or invalid speed and unknown battery are no hint and never throw; `reset()` leaves nothing from the previous share.
7. **Movement estimator:** the gap limit follows the given value, with the 30 s default unchanged; after 90 s without observations the state is kept, one observation does not change it, and a noise-free walk is recognised within 20 s of the first one.
8. **Closed-loop simulation (PR 2):** hand-checked noise-free cases in `ClosedLoopSimulationTest`: observations arrive only while requested and 3 s after a request; a still journey pauses and sends every probe; a failed send stops the pause; missing fixes lead to a check. `AcquisitionEvaluationTest` asserts only the frozen criteria of `04-specs-location.md` and prints the comparison.
9. **In the app (PR 3):** `AdaptiveAcquisitionTest` runs the production tracker, planner, estimator, send policy and controller on virtual time with a fake phone that delivers only what was asked for. It covers the cadence of a still and a moving share, a pause and its probe, low battery and recovery, a failed send, and that nothing is requested after stop (while checking, settling and paused), sign-out, expiry, loss of precise permission or leaving the app. `ObservationPublishTest` covers how long the #47 fallback waits.
10. **Context and log (PR 4):** `AdaptiveAcquisitionTest` covers the counts of cadence changes, received and usable observations, the seconds until the probe, that they survive leaving the app and start at zero for a new share. `ObservationPublishTest` covers tried and confirmed sends. `ContextViewModelTest` (fake source, Turbine) covers both reaching the UI state and the log, and being absent while the #47 interval is in use.

Every test must be able to fail: break the rule it checks once and confirm the test goes red, as required by `AGENTS.md`.
