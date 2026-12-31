# 04. Functional Specifications: Location (F04–F10, F23–F29)

> Part of the functional specs. See also: [account & family](04-specs-account-family.md) · [moments](04-specs-moments.md) · [communication & privacy](04-specs-communication.md)

## F04 — Permissions & Privacy Onboarding (P0)

**Purpose:** explain clearly the location, camera/photo picker and notification permissions before the related feature is used.

**Main flow:** (1) Show a disclosure; (2) ask for location permission only when the user opens Map, Check-in or Sharing; (3) handle `Precise` or `Approximate`; (4) if denied, guide the user to Settings without locking chat or moments.

**Exceptions:** permanently denied, revoked mid-session, system GPS off, device without suitable Play services.

**Done when:** `ACCESS_BACKGROUND_LOCATION` is not requested in the MVP; the app never sends the user to Settings in an endless loop; the UI stays usable when location is denied.

## F05 — Family Map & Member Location Cards (P0)

**Purpose:** see the members who are currently choosing to share their location with you.

**Main flow:** (1) Open the map; (2) load the list of members the user may see; (3) show a marker, name, last-update time and an accuracy circle where appropriate; (4) tap a marker for details; (5) update on a real-time hint or a refresh.

**Exceptions:** no location yet, `OFF`/`PAUSED`, old coordinates, poor GPS accuracy, Maps API error.

**Done when:** a stale location is never called Live; markers are never shown to people without permission; when the map fails, a fallback status list is shown.

## F06 — Manual Location Sharing / Stop Sharing (P0)

**Purpose:** turn location sharing on and off through an explicit action while the app is open.

**Main flow:** (1) Choose `Share My Location`; (2) choose recipients or the whole family, and a duration; (3) confirm; (4) obtain a GPS fix with a timeout; (5) send location + accuracy + timestamps; (6) a Stop Sharing button is always reachable.

**Exceptions:** location denied, GPS timeout, network error after the fix, the share is revoked, duplicate upload request. An omitted recipient list means the whole family; an explicitly empty list is rejected.

**Done when:** stopping makes the API stop returning the location as active; the user can stop without any parent's approval; sharing never restarts by itself after logging in elsewhere.

## F07 — Session-based Location Sharing (P1)

**Purpose:** share repeatedly while the **app is in the foreground**, within a time-limited session.

**Main flow:** (1) Choose a 15/30/60-minute session (suggested values); (2) the app obtains location under a battery-saving policy while in the foreground; (3) send an update on a significant change or after the refresh interval; (4) end on expiry or when the user stops.

**Exceptions:** moved to background, app killed, GPS/network turned off, permission revoked.

**Done when:** if the app goes to the background and F24 is not available, the UI openly states that updates may stop; no continuous background positioning is promised; the server checks expiry itself.

## F08 — Saved Places (P1)

**Purpose:** save Home, School, Work or favorite places.

**Main flow:** (1) Pick a location on the map or search for a place; (2) enter a name and description; (3) choose private/shared; (4) save; (5) view/edit/delete according to permissions.

**Exceptions:** invalid coordinates, duplicate place, network lost while saving.

**Done when:** private/shared visibility is enforced correctly; creating a place by picking it on the map does not need GPS.

**On the family map (#442, merged after `v1.0.0-rc9`):** saved places appear with a marker and a circle of their radius. Tapping one shows the radius, the straight-line distance from the person's last fix, and "Within radius", "Outside radius" or "Low GPS accuracy" (worse than 100 m). This is a hint only: the server still decides whether a check-in is `VERIFIED`. The places are loaded each time the map is shown and are not cached, so they are missing without a network.

## F09 — Manual Check-in / Check-out (P1)

**Purpose:** announce arriving at or leaving a place through a manual action, avoiding dependence on background geofencing.

**Main flow:** (1) Choose a place; (2) tap Check-in; (3) the app uses the current location **if allowed** to verify the distance, or marks the check-in `unverified`; (4) create the event; (5) family members see it in the timeline; (6) Check-out.

**Exceptions:** the user checks in while far from the place, location not granted, double check-in, forgotten check-out.

**Done when:** the check-in is recorded as `MANUAL` and is never presented as an OS-confirmed geofence entry; if no suitable fix exists it must be recorded as `UNVERIFIED`, never claimed as verified.

## F10 — Location Freshness & Availability Status (P0)

**Purpose:** show whether a location can still be trusted.

**Main flow:** the backend stores the client's `captured_at`, the server's `received_at` and the accuracy; the screen distinguishes `FRESH`, `STALE`, `UNKNOWN`, `SHARING_OFF` and `PERMISSION_UNAVAILABLE` (the permission state is only shown if the client has ever reported it).

**Exceptions:** wrong phone clock, delayed signal, out-of-order updates, user offline, app uninstalled.

**Done when:** freshness is computed primarily from the server receive time plus a plausibility check of the client timestamp; no cause is inferred from `last_seen`; an old update never overwrites a newer one arbitrarily.

## F23 — Geofence Arrival/Departure Detection (P2 — PoC)

> **Status:** not built. It is future work; manual check-in (F09) covers the need.

**Purpose:** experiment with automatically detecting entry to and exit from a declared area.

**Main flow:** (1) The user explicitly enables the feature with a place and a radius; (2) the app registers a geofence; (3) it receives a transition when the OS delivers one; (4) store the event and show the source `GEOFENCE`; (5) a switch to turn it off.

**Exceptions:** missing background location, battery optimization, geofence not triggered, GPS error, reboot, delay.

**Done when:** it only becomes core after a real-device proof of concept and an accepted latency; it never claims instant or absolutely accurate events; if it is not implemented, F09 still handles check-in.

## F24 — Background Sharing via Foreground Service (P2 — PoC)

> **Status:** opt-in proof of concept (#359), enabled in debug and release builds from current source. Testing on real devices is still pending (#259).

**Purpose:** experiment with a user explicitly enabling sharing that keeps going after leaving the app screen.

**Main flow:** (1) The user starts a session while the app is visible; (2) explain the ongoing notification and the permissions needed; (3) start a location foreground service the way the platform requires; (4) send updates when the OS allows; (5) an easy-to-find Stop button, and the session ends by itself.

**Exceptions:** service stopped by the OS, app force-stopped, permission revoked, battery saver/Doze, Android version restrictions.

**Done when:** it is tested on the target devices and Android versions; the service is never started arbitrarily from the background; background location permission is not requested silently for the MVP.

## F25 — Battery Level on Member Card (P2)

> **Status:** built (#397) and covered by unit and e2e tests. The check on two real devices is still open: T02 step 6 and T14 step 4 of the [device run](../testing/device-run-runbook.md) (#61).

**Purpose:** help a viewer understand why a location may be stale: the other phone may be low on battery.

**Main flow:** (1) The sharer's app reads the battery level from `BatteryManager` (no permission needed); (2) it sends an optional `batteryPct` (integer 0–100) with each location sample; (3) the server stores it on the sample and returns it with `GET /families/:id/locations`; (4) the member card shows the level and, below 15%, a soft hint.

**Exceptions:** an older app build does not send the field; the value is out of range; the share is stopped or expired.

**Done when:** the field is optional and adding it does not break `/v1` (Section 6.7); a value outside 0–100 is rejected with 400; the level is visible only to recipients of the active share and follows the sample's retention; the UI shows it as "as of the last update", never as a live reading, and never raises an alert or notification from it.

## F26 — "Arrived" One-tap Check-in + Chat Message (P2)

> **Status:** built (#315, #405) and covered by unit tests. No device run is recorded yet (#61).

**Purpose:** tell the family "I arrived" with one tap, combining F09 and F16.

**Main flow:** (1) The user picks a saved place and taps **Arrived**; (2) the app creates a manual check-in (F09, source `MANUAL`); (3) the app posts "Arrived at [place name]" to the family group chat (F16); (4) both requests are written to the outbox with ids derived from one local command id.

**Exceptions:** offline (both items wait in the outbox); the check-in succeeds but the message fails (retried on its own); a double tap; the place is private.

**Done when:** no new endpoint is added, it reuses `POST /families/:id/checkins` and `POST /conversations/:id/messages`; a double tap or a retry produces exactly one check-in and one message; the check-in stays `MANUAL` and is never marked GPS-verified; the name of a private place is never posted to the chat without an explicit confirmation.

## F27 — Quick Status (P2)

**Purpose:** let a member tell the family what they are doing ("At school", "On my way home", "In a meeting") without sharing a location.

**Main flow:** (1) The user picks a preset or types a short text (max 40 characters) with an optional emoji; (2) the user chooses how long it lasts (1 hour, 4 hours, until end of day); (3) the server stores it on the member's own `family_members` row with `status_expires_at`; (4) the status shows on the member card and in the member list; (5) the user can clear it at any time.

**Exceptions:** an expired status; a user who left or was removed from the family; text that is too long.

**Done when:** a member can set or clear only their own status; the server never returns an expired status; the status is visible only to members of the same family (an outsider gets 404); a status never contains or implies coordinates and is independent of whether sharing is on.

## F28 — Context Panel (P1)

**Purpose:** make the context the app reacts to visible, for the user and for the demo.

**Main flow:** (1) Open Settings, then Context; (2) the screen shows live values read from the real components: network state, location permission (precise, approximate, denied), accuracy and age of the last fix, the user's own share state, the freshness the server reports, outbox counts by state (`QUEUED/SENDING/SENT/FAILED`), and the current update interval with its reason; (3) it lists capture-to-receive-to-render latency for the last samples, using the server's `received_at`; (4) "Copy log" exports the values as JSON.

**Exceptions:** no data yet; permission denied; offline; no active share.

**Done when:** the values come from the real components and change when the network or permission changes; the exported log contains no coordinates; the screen shows only the user's own data on their own device; the latency table is described as measured on the test devices and never as production monitoring.

## F29 — Adaptive Update Interval (P1)

**Purpose:** save battery during a sharing session by changing how often the app sends a location, based on context.

**Main flow:** (1) During an F07 session, a pure function `UpdatePolicy(speed, batteryPct, accuracy)` returns the interval before the next send; (2) proposed for testing, not an Android standard: moving 15 s, default 30 s, stationary or battery below 15% 90 s; (3) the interval never exceeds 90 s, so the receiver still sees `FRESH` (limit 2 minutes, Section 6.4); (4) the UI shows the current interval and why ("every 90 s: you seem stationary"); (5) the app counts sends against a fixed 30-second baseline.

**Exceptions:** speed unavailable (use the default); GPS jitter while stationary; poor accuracy (never speeds the interval up); the session ends or the user stops.

**Done when:** the policy is a pure function with unit tests; it uses the speed of the fused location fix and `BatteryManager`, so it needs no extra permission (no `ActivityRecognition`); the server's expiry and freshness rules are unchanged; the report states the measured number of sends against the fixed baseline, with the test conditions.

### F29 extension: Replay experiment (issue #98)

**Purpose:** define the offline, deterministic **Replay Experiment** that feeds one synthetic journey through update policies and reports a comparison. It measures tracking quality only. It does not measure battery and must not be used to claim an algorithm is better.

**Placement:** Kotlin, in the `app` module `test` source set, package `com.familyconnect.app.core.location.replay`. It reuses the production `UpdatePolicy` types (`FixedUpdatePolicy`, `AdaptiveUpdatePolicy`) unchanged and they stay `internal`. No new Gradle module, production endpoint or screen.

**Entry point:** `ReplayRunner.run(fixturePath, configPath, outPath)`. A thin JUnit entry reads `REPLAY_FIXTURE`, `REPLAY_CONFIG` and `REPLAY_OUT` from the environment and writes JSON to `app/app/build/replay/` by default. With no variables it runs every fixture in `app/app/src/test/resources/replay/fixtures/` with the default config. Needs no phone, no network service and no production data.

```
REPLAY_FIXTURE=<file> REPLAY_CONFIG=<file> ./gradlew :app:testDebugUnitTest --tests '*ReplayEntry'
```

PowerShell form: `$env:REPLAY_FIXTURE=<file>; $env:REPLAY_CONFIG=<file>; ./gradlew :app:testDebugUnitTest --tests '*ReplayEntry'`

#### Fixture input (JSON, schemaVersion 1)

All times are integer milliseconds relative to journey start (`tMs`, first value 0), never wall-clock.

- `id` (string), `description`, `durationMs`.
- `truth`: `{tMs, lat, lon}` array with strictly increasing `tMs`; position between points is linearly interpolated; the evaluation grid ends at `durationMs`, so the last truth point sits at `durationMs`.
- `observations`: `{tMs, lat, lon, accuracyM, speedMps?}` array with strictly increasing `tMs` (what the device reported; `speedMps` optional). A missing fix is the absence of observations over a range.
- `battery`: optional `{tMs, pct}` array, a step function whose value holds until the next entry; absent means the policy sees `batteryPct = null`.
- `network`: events over window `[fromMs, toMs)`: `outage` fails every send whose `sentAt` falls in the window and the sender sees the failure; `delay` delivers a send in the window at `sentAt + delayMs` (delay is 0 outside any delay window); `loss` makes a send in the window look successful but never delivers it.

Validation rejects the whole fixture with an error naming the file, the field path or line, and the reason: non-finite coordinates or `lat` outside `[-90,90]` or `lon` outside `[-180,180]` (NaN and infinity included); negative or non-finite `accuracyM`; negative or non-finite `speedMps` when present; `battery.pct` outside 0..100; non-strictly-increasing `tMs` in `truth`, `observations` or `battery`; a `network` window with `toMs <= fromMs`; negative `delayMs`. Fixtures use synthetic coordinates only and never contain production data.

#### Config (JSON)

- `policies`: list of `{name: "fixed"|"adaptive"}`. The production policies have no tunable parameters, so the report records names only.
- `seed`: integer, default fixed value; affects only random loss.
- `gridMs` 1000, `fixWindowMs` 5000, `freshnessMs` 120000 (the `FreshnessWindow`), `maxResendAgeMs` 120000 (mirrors the app's `MAX_RESEND_AGE`).
- `randomLoss`: default off as `{enabled: false, probability: 0}`; when enabled, loss is drawn from a PRNG initialised from `seed`. With random loss off the output does not depend on `seed`.

Config validation: `gridMs` must be a positive integer (a zero or negative grid would never advance); `fixWindowMs`, `freshnessMs` and `maxResendAgeMs` must be at least 0; `randomLoss.probability` must be within [0, 1]; a policy name other than `fixed` or `adaptive` is rejected. Rejections use the same error format as fixtures and apply to direct calls of the replay as well as to the command.

#### Sender model (mirrors the production send loop, per policy run)

- First attempt at `t = 0`.
- At attempt time `t`, take the observation nearest to `t` within `[t - fixWindowMs, t + fixWindowMs]` (ties go to the earlier one); `capturedAt` is that observation's `tMs` and `sentAt = max(t, capturedAt)`. If none exists it is a fix failure: nothing is sent, it is not an attempt, and the next attempt is `t + min(interval, 30 s)` with `interval` from the policy using the last known context (default context if none yet).
- The context for the next interval is the speed and accuracy of the latest fix taken (as production keeps `lastFixContext`) plus the battery percentage at `sentAt`. After a successful send, `nextAttempt = sentAt + policy.next(context).interval`.
- A send whose `sentAt` is inside an `outage` window fails: `failedSends` increases, the sample is kept and retried at `sentAt + min(interval, 30 s)`; if at retry time `retryTime - capturedAt > maxResendAgeMs` the sample is discarded and a new fix is taken instead.
- Every send reaching the network layer counts in `attempted` (failed and lost ones included); `delivered` counts samples that reached the receiver. Delivery is at `deliveredAt = sentAt + delay`. The sender stops at `durationMs`.

#### Receiver model

The receiver holds the last delivered sample, the **Receiver View**. A delivery at `deliveredAt` replaces the held sample only if its `capturedAt` is newer (older out-of-order samples are ignored). Events at time `t` are applied before the grid point at `t` is measured. Before the first delivery the view is unknown.

#### Evaluation grid and metrics

- Grid points at `t = 0, gridMs, 2*gridMs, ...` up to and including `durationMs` (with 1000 ms that is `durationMs/1000 + 1` points).
- `unknownSeconds`: grid points before the first delivery, reported separately and excluded from error and capture-age statistics.
- `noUsableInformationSeconds` (**Usable Information**): unknown grid points plus grid points where `t - heldDeliveredAt > freshnessMs`.
- Both are durations in seconds: the number of matching grid points times `gridMs / 1000`. Every grid point weighs the same, including the one at `durationMs`, so a total can exceed the true gap by up to one `gridMs`. The default `gridMs` of 1000 makes the count and the seconds equal, and all hand-checked numbers use it.
- Position error at a grid point is the great-circle (haversine, `R = 6371008.8 m`) distance between interpolated truth and the held sample position. Median and P95 cover all known grid points, stale ones included.
- Capture age at a grid point is `t - heldCapturedAt`; report median, P95 and max in seconds.
- If no grid point is known (`knownPoints` is 0, for example when every send is lost), the statistics have no data: `positionErrorM` and `captureAgeS` are written as `null`, not 0, and every grid point is counted in `unknownSeconds` and `noUsableInformationSeconds`. Nearest-rank is only defined for at least one value.
- Percentiles are nearest-rank on sorted values, `rank = ceil(p * n)`, 1-based (median is `p = 0.5`). The grid is uniform, so every grid point counts equally.
- Numbers are rounded to three decimals when written.

#### Report (JSON output)

Fields: `schemaVersion`; `fixture {id, sha256}` (SHA-256 of the fixture file bytes after normalising `\r\n` to `\n`); `config` with every effective setting, policy names, and `seed`; and `policies[]`, each with `name`, `attempted`, `fixFailures`, `failedSends`, `lost`, `delivered`, `gridPoints`, `knownPoints`, `unknownSeconds`, `noUsableInformationSeconds`, `positionErrorM {median, p95}` and `captureAgeS {median, p95, max}`.

The report holds no wall-clock time and no absolute paths, so the same fixture, config and seed give byte-identical output. It compares tracking quality in replay; it does not measure battery and must not be used to claim an algorithm is better.

#### Planned fixtures

PR 2 and PR 3 add the fixtures below.

| Fixture | Purpose |
|---|---|
| `stationary-offset` | Known, hand-checkable error. |
| `stationary-jitter` | GPS jitter while stationary. |
| `steady-travel` | Constant movement. |
| `stop-start` | Movement with pauses. |
| `turn` | Direction change. |
| `missing-fixes` | Gaps in observations. |
| `outage-delay` | Network outage and delayed delivery. |

### F29 extension: Movement state (issue #99)

**Purpose and placement (PR 1):** during an active foreground **ShareSession** the sharer's device estimates `STATIONARY`, `MOVING` or `UNKNOWN` from **Observation**s. This is device **Movement State**, not server **LocationFreshness**; estimated coordinates and uncertainty never leave the estimator and are not GPS accuracy or `LocationFreshness`. Pure Kotlin, `internal`, `app/app/src/main/java/com/familyconnect/app/core/location/MovementEstimator.kt`, no Android imports: `MovementObservation(elapsedMs, latitude, longitude, accuracyM, speedMps)`, `MovementState`, `MovementReason { NOT_ENOUGH_EVIDENCE, SPEED_ABOVE_ENTER, SPEED_BELOW_EXIT, GAP, OUTLIERS }`, `MovementReading(state, reason, lastObservationMs)`, `MovementEstimator(nowMs: () -> Long)` with `observe()`, `reading()`, `reset()`. `nowMs` is an injected monotonic clock; `lastObservationMs` is the last accepted observation's `elapsedMs` (`null` after `reset()` or a gap detected by `reading()`). PR 1 adds only the estimator and unit tests; replay, Android collection, ViewModel and Context are PR 2 and PR 3.

**Filter:** constant-velocity Kalman filter, position measurements only, local metric frame (equirectangular around the first accepted observation, `R = 6371008.8 m`, longitude difference wrapped to `[-180, 180]`, x east, y north). Equal axis noise, so one shared 2x2 covariance `[position, velocity]`; real elapsed-time propagation with white-acceleration process noise `sigma_a = 0.5 m/s^2`; measurement sigma per axis `max(accuracyM, 3 m)`. On (re)initialisation velocity is 0, initial velocity sigma 5 m/s, position sigma = measurement sigma.

**Input boundary:** ignore non-finite or out-of-range coordinates (`latitude` outside `[-90, 90]`, `longitude` outside `[-180, 180]`), missing, negative or non-finite `accuracyM`, `accuracyM > 100 m`, and `elapsedMs` not strictly greater than the last seen one. Non-finite or negative `speedMps` counts as missing. A numerically invalid filter state resets to `UNKNOWN`. Bad input never throws.

**Outliers and gap:** reject an observation when `hypot(ix, iy) > sqrt(9.21 * S) + reach`, where `S = p00 + R`, `reach = max(speed of this observation, speed of the previous valid observation) * dt` using the propagation `dt`, and a missing speed counts as 0. The previous valid observation is the last one that passed the input checks, including the one that initialised the filter and any gate-rejected one; with no speed this is the old gate, and `reset()`, gap and reinitialisation do not leak a speed from an earlier track. Three consecutive rejections reinitialise from the latest one with state `UNKNOWN` and reason `OUTLIERS`, and an accepted observation resets the counter. More than 30 s since the last accepted observation resets the filter to `UNKNOWN`, reason `GAP`, on `observe()` and on `reading()`; exactly 30 s is not a gap.

**State machine:** enter `MOVING` when estimated speed is `>= 1.0 m/s` and OS `speedMps` is present and `> 0.5 m/s`, continuously for 10 s; a missing, negative or non-finite `speedMps` never enters `MOVING`. Enter `STATIONARY` continuously for 20 s: when OS `speedMps` is present an observation qualifies iff `speedMps <= 0.5 m/s` and the estimated speed is not consulted; when missing it qualifies iff estimated speed `<= 0.5 m/s`. In between keep the current state (`UNKNOWN` stays `UNKNOWN`); ignored or rejected observations are not evidence, and an accepted non-qualifying observation restarts the evidence timer. `reason` records the transition and persists until the next one.

**Why OS speed:** in an offline review simulation (independent noise per fix, not part of the repo), a position-only estimate still reported `MOVING` for a large share of stationary jitter (the earlier figure came from a filter with a covariance bug). OS speed is therefore required for `MOVING` and decides `STATIONARY`; the Kalman estimate confirms movement and rejects outliers. No stronger claim is made for the filter. Kalman filtering is an established method; the team's contribution is the implementation, parameter choices and evaluation.

**Frozen evaluation criteria (PR 2):** replay runs this same estimator. Tuning uses only new development fixtures; the 7 existing #98 fixtures are evaluation only, downsampled to 5 s. Pass: `stationary-jitter` never enters `MOVING`; on `stop-start`, start is detected within 20 s and stop within 30 s. If evaluation fails, fix using development fixtures only and record how many times evaluation was run. All numbers are frozen before the first evaluation run.

**Replay (PR 2):** `MovementReplay` (test source set, `core/location/replay`) feeds a `ReplayFixture` to the production `MovementEstimator` at the app cadence: the first observation in each `[k*5000, (k+1)*5000)` window (an empty window gives none), `elapsedMs = tMs`, injected clock = replay time, with `reading()` called once per second so a gap over 30 s is visible. Events are processed in time order: selected observations at their own `tMs` and one-second `reading()` ticks, with the injected clock set to each event's time, an observation handled before a tick at the same time, and each change recorded at the event's time. It returns the `(tMs, state, reason)` changes; `ReplayEntry` writes `build/replay/<name>.movement.json` with no wall clock or absolute paths. Development scenarios are generated in code (seeded `java.util.Random`, synthetic coordinates); the 7 #98 fixtures are evaluation only.

**Evaluation results (PR 2):** parameters frozen at commit `7cdad18`; the evaluation passed on its first run and no parameter or criterion changed afterwards. Evaluation was run again after the replay event-order fix with identical results. The fixtures are synthetic and carry a clean OS speed: every `stationary-jitter` speed is below the 0.5 m/s veto, so that pass follows from the rule and does not test the filter. None of this says anything about real devices.

| Fixture | State changes `(tMs, state, reason)` | Result |
|---|---|---|
| `stationary-jitter` | `(25000, STATIONARY, SPEED_BELOW_EXIT)` | pass: never `MOVING` |
| `stop-start` | `(15000, MOVING, SPEED_ABOVE_ENTER)`, `(140000, STATIONARY, SPEED_BELOW_EXIT)`, `(255000, MOVING, SPEED_ABOVE_ENTER)` | pass: starts at 0 s and 240 s detected after 15 s each (≤ 20 s); stop at 120 s detected after 20 s (≤ 30 s) |
| `stationary-offset` | `(25000, STATIONARY, SPEED_BELOW_EXIT)` | reported only |
| `steady-travel` | `(15000, MOVING, SPEED_ABOVE_ENTER)` | reported only |
| `turn` | `(15000, MOVING, SPEED_ABOVE_ENTER)` | reported only |
| `missing-fixes` | `(15000, MOVING, SPEED_ABOVE_ENTER)`, `(86000, UNKNOWN, GAP)`, `(115000, MOVING, SPEED_ABOVE_ENTER)` | reported only |
| `outage-delay` | `(15000, MOVING, SPEED_ABOVE_ENTER)` | reported only |

**Integration (PR 3):** while a share is live (Active, not stop-pending, not expired) and the app is on screen, `ForegroundShareUpdates` launches `MovementTracker.run(isPrecise)` inside `repeatOnLifecycle(STARTED)`; `isPrecise` checks `ACCESS_FINE_LOCATION` on every call, and leaving the foreground cancels it even when the debug background service keeps publishing. `FusedMovementObservationSource` collects `MovementObservation` in a `callbackFlow` over `requestLocationUpdates` (`LocationRequest.Builder(PRIORITY_HIGH_ACCURACY, 5000)`, min update interval 5000 (both follow the Acquisition Cadence since issue #101), no batching delay, max update age 0, `GRANULARITY_FINE`; updates removed in `awaitClose`; `SecurityException` or a failed request ends the flow without crashing); `elapsedMs = elapsedRealtimeNanos / 1_000_000`, accuracy and speed only when `hasAccuracy()` / `hasSpeed()`. The tracker owns one `MovementEstimator` on `SystemClock.elapsedRealtime` (injectable for tests), refreshes `reading()` about once per second while collecting, and exposes `MovementStatus` (`NotSharing`, `PreciseLocationNeeded`, `Reading(state, reason, lastObservationMs)`) plus observation age in seconds. Cancelling `run` cancels collection without resetting the estimator; a short background trip is handled by the gap rule. A session-scope watcher resets the estimator and cancels collection when the live share ends (stop, expiry, permission loss, sign-out) or a different share starts, including while `run` is not active; approximate permission resets and reports `PreciseLocationNeeded`; observations arriving after a reset or stop are ignored. Publication and `AdaptiveUpdatePolicy` are unchanged; no background collection, no new permission or dependency. Context's Device section has a "Movement (estimated)" row: Moving / Stationary / Unknown with supporting text = reason plus observation age ("Not enough data yet", "GPS speed shows movement", "GPS speed shows you're still", "No recent GPS fix", "GPS positions jumped", "Needs precise location"), or "—" when not sharing. The interval card reads "Last GPS speed was high" for `MOVING` and "Last GPS speed was low" for `STATIONARY` (reason codes unchanged). Copy log adds movement state, reason and observation age; no coordinates, accuracy radius of the estimate or uncertainty.

**Real-device check (NOT run):** start a share with precise location; walk at about 1.4 m/s for 20 s (Context shows Moving, "GPS speed shows movement", observation age a few seconds); stand still for 30 s (Stationary, "GPS speed shows you're still"); background the app for more than 30 s and return (Unknown, "No recent GPS fix" until new fixes arrive, then recovery); stop sharing (row shows "—"). With approximate-only permission the row shows Unknown, "Needs precise location". This check has NOT been run.

### F29 extension: Event-triggered updates (issue #100)

**Purpose and scope:** while the app is on screen with precise location, a live **ShareSession** publishes an **Observation** when it differs enough from the **Last Acknowledged Sample**, or after 90 s. Approximate permission and the debug background service have no observation stream and keep the #47 interval policy. Acquisition is unchanged (5 s, #99); adaptive acquisition is #101. API, server expiry, recipient checks and **LocationFreshness** are unchanged. The 90 s wait is a best-effort target: it needs a fix, a network and a running app. Only actual observations are sent; nothing predicted is sent or shown as measured.

**Placement (PR 1):** pure Kotlin, `internal`, no Android imports and no clock, `core/location/EventUpdatePolicy.kt`. Replay and the app run this same class. It keeps the **Last Acknowledged Sample** in memory only (position, accuracy, **Movement State**, course) and the state of the current attempt; `reset()` clears both when the share ends or changes. PR 1 changes no app behaviour.

**Direction:** `MovementEstimator` adds a course to `MovementReading`: degrees clockwise from north in `[0, 360)`, present only when the state is `MOVING` and the estimated speed is at least 2 m/s, because slower courses are dominated by GPS noise. It stays on the device. Estimated coordinates and uncertainty still never leave the estimator.

**Decision:** for each observation, the first matching rule wins. "Since the last attempt" is measured between observation times; when this policy has no attempt of its own (for example after a process restart), the time since the last acknowledged send is used instead. When nothing was ever sent in this share there is no spacing, so the first usable fix is sent at once.

| # | Condition | Decision and reason |
|---|---|---|
| 1 | Coordinates or accuracy missing, non-finite or out of range | hold `INVALID_FIX` |
| 2 | Less than 10 s since the last attempt, or less than 15 s when that attempt failed | hold `MIN_SPACING` |
| 3 | A failed sample is pending and less than 30 s old | retry that same sample, `RETRY` |
| 4 | No Last Acknowledged Sample: accuracy at most 100 m | send `FIRST_FIX` |
| 5 | 90 s since the last acknowledged send (since the share started when there is none) | send `MAX_WAIT`, whatever the accuracy |
| 6 | Battery below 15% | hold `LOW_BATTERY` |
| 7 | Accuracy above 50 m | hold `POOR_ACCURACY` |
| 8 | The movement estimator did not accept this observation | hold `OUTLIER` |
| 9 | State changed between `STATIONARY` and `MOVING` | send `STARTED_MOVING` / `STOPPED_MOVING` |
| 10 | Course differs by more than 45 degrees on this and the previous accepted observation | send `TURNED` |
| 11 | Moved more than 50 m and more than the sum of both accuracies | send `MOVED`, or hold `MIN_SPACING` when less than 15 s since the last attempt |
| 12 | Otherwise | hold `NO_CHANGE` |

Observation times are not exactly 5 s apart, so every spacing and the 90 s wait are met up to 1 s early; without this, a fix arriving a few milliseconds early would cost a whole 5 s step. "Changed" always means compared with the Last Acknowledged Sample. When that sample has an `UNKNOWN` state or no course, the first known value after it is adopted without sending, so losing and regaining GPS does not cause a send by itself.

**Acknowledgement and failure:** the Last Acknowledged Sample moves only when the server confirms a send. A failed or uncertain send leaves it unchanged, so the same change is still seen by the next decision. A retry keeps sample id, capture time and `seq`; after 30 s the sample is dropped and a newer observation is sent with the next `seq`. There is never a queue of old positions.

**Parameters:** the numbers above are the values in `EventUpdateConfig`. They were tuned in PR 2 using development scenarios only, and frozen before the first evaluation run on the 7 #98 fixtures.

**Replay (PR 2):** the policy name `event` joins `fixed` and `adaptive` in the #98 runner and uses the same receiver model, grid and metrics. Its sender model mirrors the app: the first observation in each 5 s window (as in the #99 replay) goes to the production `MovementEstimator` and then to `EventUpdatePolicy.decide` at its own `tMs`. `SEND` publishes that observation; `RETRY` publishes the failed sample again. A send in an `outage` window fails and stays pending; any other send counts as acknowledged at once, including one in a `loss` window, because the sender cannot see that loss. The last attempt still stands when the journey ends. The report adds, for `event` only, the parameters and `decisions`, a count per action and reason (for example `SEND:MOVED`, `HOLD:NO_CHANGE`). Output for `fixed` and `adaptive` is byte-identical to before.

**Tuning rule (set before tuning):** candidates change one parameter at a time from the initial values: distance 30 m and 75 m, turn 30 and 60 degrees, spacing for state and turn events 15 s. They run only on development scenarios generated in code with a fixed seed. A candidate replaces the initial value only if, in every development scenario, it has no more sends and no higher P95 position error, and is better on at least one of them somewhere. Otherwise the initial value stays, because the result is a trade-off and not an improvement.

**Tuning result:** no candidate met the rule (each was better somewhere and worse somewhere else), so the initial values stay and are now frozen. Development scenarios, 600 s each, sends / P95 position error:

| Scenario | fixed 30 s | #47 | event |
|---|---|---|---|
| City drive with turns and stops | 21 / 240 m | 17 / 285 m | 41 / 125 m |
| Walk with turns | 21 / 40 m | 21 / 40 m | 14 / 48 m |
| Slow bike with turns | 21 / 74 m | 21 / 74 m | 30 / 52 m |
| Indoors, not moving | 21 / 19 m | 7 / 20 m | 7 / 20 m |
| Drive, 45 s and 120 s outages | 21 / 518 m | 17 / 561 m | 39 / 313 m |
| Drive, 40 s without fixes | 20 / 297 m | 16 / 338 m | 37 / 154 m |

The policy trades sends for error: about twice the sends of fixed 30 s when driving for about half the P95 error, and fewer sends but a larger error than fixed 30 s when walking.

**Frozen evaluation criteria:** evaluation runs the three policies on the 7 #98 fixtures. There is no "must win" criterion: sends, position error and capture age are reported for every fixture, including where the new policy is worse. Pass or fail covers safety only: (a) in every fixture two attempts are at least 9 s apart; (b) in `stationary-jitter` every send is `FIRST_FIX` or `MAX_WAIT`; (c) in fixtures with no network event and no missing window, consecutive acknowledged sends are at most 95 s apart (90 s plus one observation step). These fixtures, and results of an earlier draft (PR #206) on them, were seen before this policy was designed, so they are not blind. If evaluation fails, the fix uses development scenarios only and the number of evaluation runs is recorded here.

**Evaluation result (PR 2):** parameters frozen in commit `ebadcd0`; all three safety criteria passed on the first evaluation run and nothing changed afterwards. Sends / median / P95 position error:

| Fixture | fixed 30 s | #47 | event |
|---|---|---|---|
| `steady-travel` | 11 / 140 m / 280 m | 21 / 70 m / 140 m | 21 / 70 m / 140 m |
| `turn` | 11 / 141 m / 280 m | 21 / 70 m / 139 m | 21 / 69 m / 139 m |
| `stop-start` | 13 / 34 m / 136 m | 15 / 20 m / 203 m | 19 / 15 m / 65 m |
| `missing-fixes` | 9 / 48 m / 135 m | 18 / 24 m / 90 m | 13 / 36 m / 132 m |
| `outage-delay` | 11 / 117 m / 396 m | 11 / 117 m / 396 m | 17 / 72 m / 342 m |
| `stationary-jitter` | 11 / 6 m / 7 m | 4 / 6 m / 7 m | 4 / 6 m / 7 m |
| `stationary-offset` | 11 / 10 m / 10 m | 4 / 10 m / 10 m | 4 / 10 m / 10 m |

- **Better:** `stop-start`, where the stop and the start are sent once detected, and `outage-delay`, where the first new sample after the outage arrives sooner. Both cost more sends, and in `outage-delay` 6 sends failed instead of 3.
- **Worse:** `missing-fixes`, a 3 m/s journey: larger error than #47 because it sends less often.
- **No gain over #47:** steady travel, the turn (`TURNED` fired once) and standing still.
- Median capture age is never higher than with #47 except in `missing-fixes` (12 s instead of 8 s). While standing still it is 39-40 s, instead of 14-15 s with fixed 30 s.

The fixtures are synthetic. None of this measures battery use or real devices, and it does not show that one policy is better in the field.

**Publication (PR 3):** `LocationSharingController.publishObservation` runs the policy for the live share and publishes the observation itself, without asking for a second fix. It uses the same lock, sample storage, error handling and share-ending rules as the other sends.

- **Capture time** is the time the fix was measured: the phone clock now, minus the age of the observation on the monotonic clock. It is never refreshed by a retry. The #47 path now also uses the fix's own time (`LocationFix.capturedAt`) instead of the time it was received.
- **Every acknowledged send** updates the Last Acknowledged Sample, including the first sample of the share, a manual retry and the #47 path. A new share, or the end of a share, resets the policy.
- **Fallback:** the #47 loop stays quiet while observations keep arriving (one handled in the last 30 s; longer when issue #101 asks less often) and works as before otherwise. So approximate permission, the debug background service, and a phone whose observation stream stops still publish and still show a location error.
- **Stop, expiry, permission loss and sign-out** drop the pending sample as before; an observation that arrives after that is ignored, and an ended share is never resumed.
- **Send log:** the same columns. For these sends `reason` is the policy reason and `intervalSeconds` is 90, the longest wait.

**App and Context (PR 4):** while the app is on screen with precise location, `MovementTracker` hands each observation it accepts for the live share, with its movement reading and age, to `publishObservation`. If the server or the clock ends the share there, the user sees the same message as for the other sends. The family map is unchanged: it shows samples the server accepted.

Context shows the policy that is really in use. While observations arrive: "When you move", "or at least every 90 s", and what the latest check decided. The "Last update sent" row adds why it was sent. The "Device suggests" row is hidden then, because it describes the #47 interval. Otherwise the card shows the #47 interval as before. Holds are kept only as the latest one and a count since the last send, in memory. Copy log adds the policy in use, the latest action and reason, the hold count, the last send reason and the policy parameters; no coordinates, distance or course.

**Real-device check (NOT run):** start a share with precise location and open Context: the card says "When you move". Stand still for 3 minutes: about one send per 90 s. Walk 100 m: sends with the reason that you started moving or moved away. Turn on airplane mode for 60 s while walking, then off: one new position arrives, no burst of old ones. Stop: sends end at once. Switch to approximate location: the card shows an interval again.

**Known limit:** at about 3.4 m/s and above, 50 m is passed within the 15 s spacing, so `MOVED` alone already sends at every opportunity and `TURNED` can only make a send up to 5 s earlier. Replay reports sends per reason so this can be judged.

### F29 extension: Adaptive acquisition (issue #101)

**Purpose and scope:** while the app is on screen with precise location, a live **ShareSession** asks the phone for location less often when the sharer is not moving. This decides when to *ask* for an **Observation**; "Event-triggered updates" still decides alone which ones are *sent*. Approximate permission and the debug background service keep the #47 interval. No new permission, foreground service, motion sensor, endpoint or change to **LocationFreshness**. Requests always use high accuracy: after a pause the next observation is also sent, so a coarser one would only make the **Receiver View** worse.

**Placement (PR 1):** pure Kotlin, `internal`, no Android imports and no clock, `core/location/AcquisitionPlanner.kt`. PR 1 changes no app behaviour.

**Acquisition Cadence:**

| Mode | Location requested | Used when |
|---|---|---|
| `CHECKING` | every 5 s, for at most 60 s | the app was opened, the **Movement State** was lost, or an observation contradicts it |
| `MOVING` | every 15 s | the state is `MOVING` |
| `SETTLING` | every 15 s | the state is `STATIONARY`, but not yet for 2 minutes without a hint |
| `DEFAULT` | every 30 s | the state is still unclear after a check, or the last send is not confirmed |
| `PAUSED` | off until the next **Movement Probe** | the state has been `STATIONARY` for 2 minutes, or battery below 15% |
| `PROBING` | every 5 s, for at most 15 s | a Movement Probe is due, or a send is pending during a pause |

15, 30 and 90 s are the experiment values of #47 and issue #101. 5 s is the cadence at which the movement estimator was evaluated (#99), so a state is only decided from observations that dense or from an unusually long run of sparse ones. They are the values in `AcquisitionConfig`; the only one changed after an evaluation is the 2 minutes of `SETTLING`, see "Evaluation run 1".

**Movement Probe:** due 90 s after the last send the server confirmed, on a monotonic clock. Counting from the last observation instead could give one just before the 90 s wait of the event policy is over: it would be held, and the viewer would see `STALE` before the next one. A pause therefore starts only when a send is confirmed, nothing is pending and those 90 s are not over; otherwise the mode is `DEFAULT`.

**Hint:** an accepted observation contradicts the state when the state is `STATIONARY` and its speed is above 0.5 m/s, or it is more than 50 m and more than the sum of both accuracies away from the previous accepted observation (this catches a journey that is standing at a traffic light during the probe); or when the state is `MOVING` and its speed is at most 0.5 m/s. A missing or invalid speed is no hint. Only accepted observations count.

**Transitions**, evaluated after each observation and at least once per second:

| From | Condition | To (reason) |
|---|---|---|
| start | app opened or new share | `CHECKING` (`STARTED`); battery below 15%: `PROBING` (`STARTED`) |
| `CHECKING` | state known, latest observation is no hint, and the state changed during this check or accepted observations cover 20 s of it | the mode of that state |
| `CHECKING` | 60 s passed | `DEFAULT` (`UNSETTLED`) |
| `MOVING` | state lost / hint | `CHECKING` (`STATE_LOST` / `POSSIBLE_STOP`) |
| `SETTLING` | state lost / hint | `CHECKING` (`STATE_LOST` / `POSSIBLE_START`) |
| `DEFAULT` | state known and latest observation is no hint | the mode of that state |
| `PAUSED` | probe due | `PROBING` (`PROBE_DUE`) |
| `PAUSED` | a send is pending (for example a manual one) | `PROBING` (`SEND_PENDING`) |
| `PAUSED` | state is no longer `STATIONARY` | `CHECKING` (`STATE_LOST`) |
| `PAUSED` | not 2 minutes of standing still, because the battery recovered or a late observation was a hint | `SETTLING` (`STATIONARY`) |
| `PROBING` | accepted observation with a hint | `CHECKING` (`POSSIBLE_START`) |
| `PROBING` | state is no longer `STATIONARY` | `CHECKING` (`STATE_LOST`) |
| `PROBING` | accepted observation and a newer confirmed send | the mode of `STATIONARY` |
| `PROBING` | 15 s passed without an accepted observation | `CHECKING` (`PROBE_MISSED`) |
| `PROBING` | 15 s passed with one, but the send is not confirmed | `DEFAULT` (`SEND_PENDING`) |

The mode of `MOVING` is `MOVING` (`MOVING`). The mode of `STATIONARY` is `SETTLING` (`STATIONARY`) until the state has held for 2 minutes without a hint, then `PAUSED` (`STATIONARY`), or `DEFAULT` (`SEND_PENDING`) when a pause may not start. The 2 minutes keep a stop at a traffic light from pausing the location. `DEFAULT` never goes back to `CHECKING` by itself, so where GPS is poor the 5 s cadence is not used for ever: each loss of state gets one check.

**Low battery:** below 15% the event policy sends only the first position and one every 90 s, so the state and hints are ignored: the mode is `PAUSED` or `PROBING` with reason `LOW_BATTERY`, and `DEFAULT` while a pause may not start or after a missed probe. A pause then starts only after an accepted observation.

**Movement estimator:** the gap that clears the state becomes the requested cadence plus 20 s, at least 30 s: 30 s at 5 s, 35 s at 15 s (`MOVING` and `SETTLING`), 50 s at 30 s, and 110 s for `PAUSED` and `PROBING` (cadence 90 s). Results at the 5 s cadence do not change.

**Closed-loop simulation (PR 2):** `ClosedLoopSimulation` (test source set, `core/location/replay`) runs the production `AcquisitionPlanner`, `MovementEstimator` and `EventUpdatePolicy` together on a synthetic journey, in 1 s steps. An observation reaches them only while location is requested: the first one 3 s after each new request, then one per requested interval; when the journey has no fix at that moment, the next available one. The server answers 1 s after a send; a send in an `outage` window fails and stays pending. It is compared with today's fixed 5 s acquisition under the same rules. This is closed-loop testing: what the app sees depends on what it asked for. The #98 replay is different: there a fixed observation stream feeds the send policies, so it cannot show whether sparse acquisition notices movement. The #47 fallback is not simulated.

**Frozen evaluation criteria (PR 2):** the parameters are the ones above and are not tuned. Four journeys, 10 seeds each, with the noise of the #100 development scenarios (independent per fix, sigma 4 m, reported accuracy 8 to 10 m): `still` (15 min), `walk-rest` and `drive-rest` (rests of 180 to 270 s between straight 180 s legs at 1.4 and 10 m/s) and `city-drive` (#100). Pass or fail, in every run: (a) a pause never lasts past 90 s after the last confirmed send; (b) confirmed sends are at most 110 s apart; (c) in `walk-rest` and `drive-rest` every start is reported as `MOVING` within 120 s; (d) and every stop as `STATIONARY` within 40 s. Observations received, time with location requested, sends, position error and detection times are reported for both ways of acquiring, including where the new one is worse, also for the 7 #98 fixtures, a drive with an outage, one without fixes for 40 s, and a walk on low battery. That nothing is requested after a share stops is tested on the production `MovementTracker` in PR 3. If evaluation fails, the failure is recorded here before anything changes.

**Evaluation run 1 (PR 2): failed.** Parameters and criteria frozen in commit `7c67e77`. (a), (b) and (c) passed; the slowest start was reported after 114 s. **(d) failed:** in `drive-rest` 13 of 30 stops took longer than 40 s, the worst 108 s. The fixed 5 s acquisition also misses this limit there (worst 54 s), because the simulated speed of a standing car is above 0.5 m/s in about one fix in ten, and each such fix restarts the 20 s of evidence of the movement estimator. The run also showed a problem that no criterion covers: in `city-drive` the location is paused at red lights and the car drives on unnoticed, so the P95 position error rises from 140 m to 331 m.

**Change after run 1:** `SETTLING` was added. It was chosen on 20 other seeds (101 to 120), where waiting 1, 2 or 3 minutes before a pause brought the `city-drive` P95 error from 394 m to 146 m (138 m with fixed 5 s). 1 and 2 minutes were equal there because no simulated stop is longer than 60 s; 2 minutes was chosen because real traffic lights can be. Criterion (d) was **relaxed** by a team decision: the 40 s cannot be met with the #99 estimator even at a fixed 5 s, and a late stop does not put the position wrong, it only delays the pause.

**Frozen criteria for run 2 (PR 2):** journeys as before with new seeds 11 to 20. (a), (b) and (c) are unchanged. (d) in `walk-rest` and in `drive-rest`, the median time to report a stop is at most 15 s above that of fixed 5 s acquisition. (e, new) in `city-drive` the mean P95 position error is at most 25% above that of fixed 5 s acquisition.

**Evaluation run 2 (PR 2): passed.** Frozen in commit `8d3ed23`; all five criteria passed. Two fixes came later, both about low battery: a missed probe no longer starts a pause, and a pause ends when the battery recovers before 2 minutes of standing still. The criteria use no battery data, and a new run gave the same table. Means of 10 seeds; "requested" is the time during which location was asked for:

| Journey | Acquisition | Observations | Requested | Sends | Error median / P95 | Start reported median / max | Stop reported median / max |
|---|---|---|---|---|---|---|---|
| `still` | fixed 5 s | 180 | 901 s | 10.0 | 5 / 10 m | - | - |
| | adaptive | 25 | 206 s | 10.0 | 5 / 9 m | - | - |
| `walk-rest` | fixed 5 s | 274 | 1371 s | 25.5 | 7 / 45 m | 22 / 63 s | 22 / 46 s |
| | adaptive | 100 | 1065 s | 23.4 | 7 / 56 m | 40 / 103 s | 30 / 45 s |
| `drive-rest` | fixed 5 s | 274 | 1371 s | 48.9 | 8 / 133 m | 13 / 16 s | 23 / 80 s |
| | adaptive | 125 | 1189 s | 43.3 | 7 / 205 m | 25 / 103 s | 34 / 80 s, 1 of 30 not reported |
| `city-drive` | fixed 5 s | 120 | 601 s | 39.9 | 59 / 134 m | 12 / 16 s | 23 / 43 s, 3 of 20 not reported |
| | adaptive | 58 | 601 s | 36.3 | 62 / 142 m | 0 / 26 s | 29 / 51 s, 14 of 20 not reported |

- **Better:** fewer observations everywhere, and much less time with location requested when the sharer stays in one place.
- **Worse:** `drive-rest`. A car that leaves during a pause is noticed up to 103 s later, so the P95 error is 205 m instead of 133 m. Short stops in `city-drive` are mostly over before they are reported; the position does not suffer.
- **One journey each, reported only:** P95 error with an outage 192 m (fixed 202 m), with 40 s without fixes 188 m (175 m), walking on low battery 121 m (114 m) with 7 observations instead of 120. On the 7 #98 fixtures it is at most 2 m worse, and better in `missing-fixes` (108 m instead of 129 m) and `outage-delay` (273 m instead of 288 m).

The journeys are synthetic, with noise that is independent from fix to fix. Fewer observations and less requested time are not a measurement of GPS use or battery, and nothing here shows how a phone behaves; that is #102.

**In the app (PR 3):** while `MovementTracker.run` is active it follows the planner: it updates the plan once per second and after each observation, and replaces the location request when the interval changes.

- **Request:** the interval and the minimum interval of the `LocationRequest` are both the requested cadence. During a pause there is no request at all, only the once-per-second loop of the open app.
- **Order:** an observation is handed to the send policy before the plan changes, so the request that delivered it is never cancelled with it.
- **Confirmed send:** any send the server confirmed counts, also a manual one or one of the #47 loop, timed on the monotonic clock when the tracker sees it. A send that is older than the tracker, for example of a restored share, gets its age from the wall clock once, never below zero.
- **Cancelling:** stop, expiry, sign-out, loss of precise permission, another share and leaving the app remove the request and the plan, so no probe comes later. Opening the app again starts with `CHECKING`.
- **#47 fallback:** it takes over when the next expected observation is 15 s late, and never sooner than 30 s after the last one: 45 s in `DEFAULT`, and 105 s after the confirmed send when a probe finds nothing. Without precise permission or with the app closed it is 30 s as before.
- **Debug background service:** its loop follows the same rule while the app is on screen, so it does not ask for location during a pause.

**Context and log (PR 4):** while observations are in use, the Device section has two more rows; with the #47 interval both are hidden.

- **Location checks:** what is requested now, "Every 5 s", "Every 15 s", "Every 30 s" or "Paused, next in 40 s", and why.
- **This share:** "18 received · 17 usable" (delivered by the phone, accepted by the movement estimator) and "6 sends tried · 5 confirmed" (every request to the server and its confirmation, whatever started the send).
- The counts are for the live share, in memory only. They survive leaving the app and start at zero for a new share. Copy log adds them with the number of cadence changes, the mode, the reason, the next probe and the values of `AcquisitionConfig`; no coordinates.
- A request, a change or an observation is **not** a GPS activation: Android decides when the hardware runs and may share it with other apps. The counts are no proof of battery savings.

**Real-device check (NOT run):** one phone with precise location and one viewer. Before each step tap Copy log, note the clock, and compare `acquisitionIntervalSeconds` (requested) with the change of `observationsReceived` over the time passed (observed). Android may deliver later than requested, so differences are written down, not treated as failures.

1. **Still:** start a share outdoors, put the phone down, keep Context open for 6 minutes. Expected: "Every 5 s", within about a minute "Every 15 s", about 2 minutes later "Paused, next in …". During a pause `observationsReceived` does not change; each probe adds one or a few and one send. The viewer never sees the position as stale.
2. **Recovery:** while it is paused, walk 200 m. Expected: "Every 15 s" with the reason "You're moving" at most about 2 minutes after leaving. Write down how long it took.
3. **Traffic light:** walk, stand still for 60 s, walk on. Expected: never "Paused".
4. **Leaving the app:** press Home during a pause and return after 3 minutes. Expected: `observationsReceived` grew only by what arrived after the return, and checks start at "Every 5 s".
5. **No position:** during a pause turn Location off in the phone settings. Expected: a location error at most about 2 minutes later, and recovery after it is on again.
6. **Low battery:** `adb shell dumpsys battery set level 14`, later `adb shell dumpsys battery reset`. Expected: "Battery is below 15%" and a pause, then checks again.
7. **Stop:** stop during a pause and wait 3 minutes. Expected: both rows are gone, the viewer no longer sees the share, and nothing is sent.

Repeat step 1 and 2 three times. The result is what this phone did, not a guarantee of Android timing. Energy is measured in #102, not here.

**Own marker:** while Home is on screen and location is on, the map asks for its own fix about every 5 s to move the sharer's own marker, with or without a share. These fixes are never published and do not reach the planner or the send policy. So the cadences above describe only the requests of the share: during a pause the phone may still be locating for the open map, and battery measurements (#102) must note which screen was open.

**Known limit:** movement that starts just after a confirmed send is noticed only at the next probe, so about 90 to 105 s later instead of 10 to 15 s.
