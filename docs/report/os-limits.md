# OS limits report: background location, Doze and foreground services

> **Status: draft.** Platform rules (Section 1) are taken from the official Android
> documentation. They were checked on 2026-12-01; the links are in Section 8. The F29
> numbers (Section 5) come from the **synthetic** replay in the open draft PRs #204–#207
> and may change before they merge. Every real-device number is still missing and
> is marked `PENDING` (device runs: #102, PoC notes: `W1-H5`).
>
> Required by the Definition of Done (`docs/srs/16-definition-of-done-and-references.md`).
> Tasks `W5-T1` and `W5-T2`, issue #63.

## 1. What Android allows

### 1.1 Background location limits (Android 8.0+)

- When an app runs in the background, it can get location updates "only a few times
  each hour". This applies on Android 8.0 (API 26) and higher **whatever the app's
  target SDK**. The Fused Location Provider still computes a location for a background
  app only a few times each hour, "even when your app is requesting more frequent
  location updates". [A1]
- An app in the foreground keeps the location sampling rate of Android 7.1.1. [A1]
- To get frequent updates, the app must be in the foreground or run a foreground service
  (Section 1.4). Batched FLP results and geofencing are lower-power options, but batches
  still arrive only a few times each hour. Geofence events typically arrive "every couple
  of minutes or so". [A1]

### 1.2 Location permissions

- **Foreground location** means the app reads the location while one of its activities is
  visible, or while it runs a foreground service. Anything else is **background
  location**. A feature that "constantly shares location with family members" is named
  as an example that needs background access. [A2]
- On Android 10+ background access needs `ACCESS_BACKGROUND_LOCATION`. On Android 11+
  the permission dialog has no **Allow all the time** option, so the user must turn it
  on in a settings page. Users who decline must still be able to use the app. [A2, A3]
- If the user grants only approximate location, the app gets only approximate location,
  in the background as well. Approximate means within about 3 km². Precise is usually
  within about 50 m. [A2, A3]
- When Battery Saver is on, `PowerManager.getLocationPowerSaveMode()` (Android 12+) tells
  the app whether location still works in the foreground and in foreground services with
  the screen off (`LOCATION_MODE_FOREGROUND_ONLY`). [A2]

### 1.3 Doze and App Standby (Android 6.0+)

- **Doze** starts when the device is unplugged, stationary and has its screen off. While
  in Doze, the system:
  - suspends network access;
  - ignores wake locks;
  - defers standard alarms, jobs and syncs (WorkManager included) to short
    *maintenance windows*;
  - spaces those windows further apart the longer the device stays idle. [A4]
- `setAndAllowWhileIdle()` and `setExactAndAllowWhileIdle()` alarms can fire in Doze, but
  at most once per nine minutes per app. [A4]
- **App Standby** marks an app idle when the user has not used it for a while. An app
  stops being idle when it has a foreground process (an activity or a foreground
  service) or a visible notification. If the device stays idle for a long time, idle apps
  may get network access only about once a day. [A4]
- Apps can be exempted from battery optimization. Google Play allows this only when Doze
  breaks the core function. "Safety app ... that keep their users and their families
  safe" is listed as acceptable. We do **not** ask for the exemption (Section 2). [A4]

### 1.4 Foreground services (FGS)

| Android version | Rule | Source |
|---|---|---|
| 10 (API 29) | A foreground service that uses location must declare `foregroundServiceType="location"`. | [A5, A2] |
| 12 (API 31), apps targeting 31+ | A foreground service cannot be started while the app is in the background, except in listed cases (for example a user action on a notification or widget, a geofence event, `BOOT_COMPLETED`). Otherwise the system throws `ForegroundServiceStartNotAllowedException`. | [A6, A7] |
| 13 (API 33) | Notifications need `POST_NOTIFICATIONS`. A foreground service can still start without it. If the user denies the permission, the FGS notice appears in the Task Manager but not in the notification drawer. | [A8] |
| 14 (API 34), apps targeting 34+ | Every foreground service declares a type and the matching permission: `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_LOCATION`. A `location` service also needs location turned on and `ACCESS_COARSE_LOCATION` or `ACCESS_FINE_LOCATION` granted. | [A5, A7] |
| 14 (API 34) | Location is a *while-in-use* permission. If a background app tries to **create** a `location` foreground service without `ACCESS_BACKGROUND_LOCATION`, the system throws a `SecurityException` at once. Before 14, the service started but got no location. So the service must start while an activity is visible, except in a few listed cases. | [A5, A6] |
| 14 (all apps) | Users can swipe away an "ongoing" foreground-service notification, except when the phone is locked or with **Clear all**. | [A9] |
| 15 (API 35) | `BOOT_COMPLETED` can no longer start some foreground service types (`dataSync`, `mediaPlayback`, `phoneCall`, `mediaProjection`, and others). The `location` type is not on that list, but it cannot start in the background anyway because of the while-in-use rule. | [A5, A7] |
| 16 (API 36) | Jobs started from a foreground service now count against normal job quotas. | [A7] |

The app targets SDK 35 and runs on minSdk 26 (`app/app/build.gradle.kts`), so every row
above applies to it.

### 1.5 Manufacturer battery management

The Android documentation does not cover vendor battery managers that stop apps beyond
the rules above. We make no claim about them from documentation. Any effect must come
from observation on the team's devices (Section 6.2).

## 2. What FamilyConnect does

| Limit | What the app does | Where |
|---|---|---|
| Background location a few times an hour | Session sharing (F07) runs **only while the app is in the foreground**. The F07 spec requires the UI to say that updates may stop when the app goes to the background. F24 (a background `location` foreground service) is an optional P2 PoC and is not in the app on `main` as of 2026-12-01. | F07, F24 in `04-specs-location.md` |
| While-in-use permission | The app declares only `ACCESS_COARSE_LOCATION` and `ACCESS_FINE_LOCATION`. It never asks for `ACCESS_BACKGROUND_LOCATION`, and it works with approximate location (shows an "approximate" label). | `AndroidManifest.xml`, F04 |
| Updates can stop without warning | The receiver sees freshness, not a "live" claim: `FRESH` (sample ≤ 2 min old), `STALE`, `UNKNOWN`, `SHARING_OFF`. `received_at` uses the server clock. | Section 6.4 of `06-technical-architecture.md`, F10 |
| Sessions outlive the app | The server enforces session expiry by itself, so a killed app cannot leave a share open forever. | F07 |
| Doze stops network and jobs | No background sync is promised. Chat and moments refetch on resume and on reconnect, and the outbox retries when the app is open. | `13-risks-and-limits.md`, F21 |
| Battery cost of frequent fixes | F29 changes the send interval (and, in #207, the fix interval) by context, and is capped at 90 s so the receiver stays `FRESH`. | F29, Section 5 |
| Battery-optimization exemption | Not requested. An exemption would not fix the background location limit, and the MVP is foreground only. | this report |

## 3. What the app does not promise

From `13-risks-and-limits.md` Section 13.1, plus the limits above:

- No location updates every X seconds in the background, in Doze or with the screen off.
- No background sharing at all in the MVP. If F24 ships, it is best effort: the user can
  dismiss its notification (Android 14+), stop the app from the Task Manager (13+), or
  revoke the permission.
- No protection against force-stop, uninstall, turning off GPS, location or the network,
  or vendor battery managers.
- No way to tell, from silence alone, *why* updates stopped (uninstall, GPS off,
  background, Doze, no network).
- No secret tracking, no remote start of sharing, no silent background-location request.
- No "real-time" latency figure until it has been measured (Section 4).
- No guaranteed battery saving from F29. Fewer sends is not evidence of lower energy use
  (#102).
- No always-on geofencing, guaranteed push delivery, or emergency-service replacement.

## 4. Latency method: capture → receive → render

Requirement: Section 12.3 of the test plan says "measure capture/receive/render
timestamps and report them". F28 shows the latest values on the Context screen.

| Timestamp | Clock | Taken at |
|---|---|---|
| `captured_at` | sender phone | time of the location fix, sent with the sample |
| `received_at` | server | when the API accepts the sample (stored, returned to receivers) |
| `rendered_at` | receiver phone | when the receiver's map first draws that sample |

- **capture → receive** = `received_at − captured_at`. **receive → render** =
  `rendered_at − received_at`. **End to end** = the sum.
- Each interval crosses two clocks, so clock offset is part of the result. Before each
  run, record each phone's offset from the server: half the round trip of a request whose
  response carries server time. Correct by that offset, and report the offset and its
  uncertainty next to the numbers. If the offset is larger than the effect being
  measured, the interval is reported as inconclusive.
- For each scenario report: n samples, median, p95 and max, plus conditions (devices,
  Android versions, Wi-Fi or mobile on each side, screen on, app in foreground, share
  interval, server region).
- Samples are linked by `sampleId`. Duplicates and older `sample_sequence` values are
  dropped first, as in Section 6.4.
- Logs exported from F28 contain no coordinates (F28 "Done when").

## 5. F29 synthetic replay results

Source: the replay harness and policies in draft PRs #204 (harness, fixed 30 s baseline),
#205 (movement estimator), #206 (event-triggered sending) and #207 (adaptive fix
acquisition). The table is copied from the #207 PR body.

**Test conditions.**
- Synthetic traces at sea around (0.5, 0.5), seed 29, in virtual time.
- No phone, no server, no real data.
- Metrics use a 1 s grid from trace start to end. "Stale" means the receiver's sample is
  older than 120 s, the `FRESH` limit.
- Error and age percentiles are nearest-rank over seconds that have a sample.
- `events-at-15s` takes a fix every 15 s and sends on events.
  `events+adaptive-acquisition` also changes how often it asks for a fix
  (15 / 30 / 90 s).
- The replay does not model failure backoff, and it says nothing about battery.
- To regenerate: `./gradlew :app:testDebugUnitTest --tests '*ReplayExperimentTest*'` from
  `app/` on the #207 branch. The output is in `app/app/build/reports/f29/replay.md`.

| Trace | Policy | Fix requests | Sends | Delivered | Failed | Stale s | Err p50 m | Err p95 m | Age p50 s | Age p95 s | Age max s |
|---|---|--:|--:|--:|--:|--:|--:|--:|--:|--:|--:|
| stationary-jitter | fixed-30s | 20 | 20 | 20 | 0 | 0 | 6.8 | 13.6 | 14.0 | 28.0 | 29.0 |
| stationary-jitter | events-at-15s | 40 | 9 | 9 | 0 | 0 | 7.2 | 12.1 | 39.0 | 84.0 | 89.0 |
| stationary-jitter | events+adaptive-acquisition | 15 | 7 | 7 | 0 | 0 | 7.2 | 12.1 | 42.0 | 84.0 | 89.0 |
| walk-turn | fixed-30s | 20 | 20 | 20 | 0 | 0 | 20.2 | 39.8 | 14.0 | 28.0 | 29.0 |
| walk-turn | events-at-15s | 40 | 15 | 15 | 0 | 0 | 26.8 | 58.1 | 20.0 | 42.0 | 44.0 |
| walk-turn | events+adaptive-acquisition | 36 | 14 | 14 | 0 | 0 | 29.8 | 63.7 | 22.0 | 44.0 | 59.0 |
| stop-and-go | fixed-30s | 30 | 30 | 30 | 0 | 0 | 11.6 | 37.8 | 14.0 | 28.0 | 29.0 |
| stop-and-go | events-at-15s | 60 | 16 | 16 | 0 | 0 | 12.7 | 56.1 | 28.0 | 78.0 | 89.0 |
| stop-and-go | events+adaptive-acquisition | 37 | 15 | 15 | 0 | 0 | 12.0 | 86.9 | 32.0 | 82.0 | 89.0 |
| drive | fixed-30s | 20 | 20 | 20 | 0 | 0 | 152.9 | 332.9 | 14.0 | 28.0 | 29.0 |
| drive | events-at-15s | 40 | 36 | 36 | 0 | 0 | 71.7 | 163.7 | 8.0 | 44.0 | 74.0 |
| drive | events+adaptive-acquisition | 29 | 26 | 26 | 0 | 0 | 104.1 | 319.0 | 11.0 | 44.0 | 74.0 |
| walk-gaps-outage | fixed-30s | 24 | 22 | 18 | 4 | 29 | 29.7 | 158.8 | 21.0 | 113.0 | 149.0 |
| walk-gaps-outage | events-at-15s | 48 | 22 | 14 | 8 | 44 | 38.3 | 179.3 | 28.0 | 128.0 | 164.0 |
| walk-gaps-outage | events+adaptive-acquisition | 43 | 20 | 12 | 8 | 44 | 43.9 | 179.3 | 32.0 | 128.0 | 164.0 |

**Reading, including where the adaptive policy loses** (from the PR bodies):

- **Still or slow movement.** The adaptive policy sends far less than fixed 30 s (7 vs 20
  still, 15 vs 30 stop-and-go) with similar median error. The receiver's view is older,
  though: age p95 84 s vs 28 s.
- **Stop-and-go.** p95 error rises from 38 m to 87 m, because a restart is noticed only at
  the next sparse fix.
- **Driving.** Event sending makes *more* sends than fixed 30 s and halves the error.
  Adaptive acquisition gives back much of that accuracy gain.
- **Outage.** Both event policies are worse than fixed 30 s: more failed attempts and 44
  stale seconds vs 29.
- **Tuning bias.** The movement estimator's parameters were tuned on these same synthetic
  fixtures (#205), so this table is development evidence, not an independent evaluation.
- **No energy claim.** Nothing here shows a battery saving.

## 6. Real-device evidence (pending)

### 6.1 Devices and PoC notes (`W1-H5`)

<!-- PENDING: device measurement #102 -->

| Device | Android version | Permission (precise / approximate) | Time to first fix (s) | Reported accuracy (m) | Problems seen |
|---|---|---|---|---|---|
| PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |
| PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |

### 6.2 Background, Doze and vendor behaviour observed

<!-- PENDING: device measurement #102 -->

For each device, observe what happens to an active share in each case below. Use
`adb shell dumpsys deviceidle force-idle` to force Doze and `adb shell am set-inactive
com.familyconnect.app true` for App Standby [A4].

| Device / Android | App sent to background | Screen off, app visible before | Forced Doze | App Standby | Battery Saver on | Vendor battery manager |
|---|---|---|---|---|---|---|
| PENDING | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |

### 6.3 Capture → receive → render latency (method in Section 4)

<!-- PENDING: device measurement #102 -->

| Scenario | Sender net / receiver net | n | Clock offset ± (ms) | capture→receive p50 / p95 / max (ms) | receive→render p50 / p95 / max (ms) | end-to-end p50 / p95 / max (ms) |
|---|---|--:|---|---|---|---|
| Wi-Fi ↔ Wi-Fi, same room | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |
| Mobile ↔ Wi-Fi | PENDING | PENDING | PENDING | PENDING | PENDING | PENDING |

### 6.4 F29 on real devices (`W5-T2`, #102)

<!-- PENDING: device measurement #102 -->

Report attempted and acknowledged sends against fixed 30 s, the observed callback
cadence, and the receiver's information age. Report position error only against a
documented independent reference. Report energy with its method and variability, or
mark it inconclusive (#102 acceptance criteria).

| Scenario | Device / Android | Policy | Duration (min) | Sends attempted / acked | Callback cadence p50 (s) | Receiver age p95 (s) | Energy (method) |
|---|---|---|--:|---|---|---|---|
| Stationary | PENDING | fixed-30s | PENDING | PENDING | PENDING | PENDING | PENDING |
| Stationary | PENDING | adaptive | PENDING | PENDING | PENDING | PENDING | PENDING |
| Walk with stops | PENDING | fixed-30s | PENDING | PENDING | PENDING | PENDING | PENDING |
| Walk with stops | PENDING | adaptive | PENDING | PENDING | PENDING | PENDING | PENDING |

## 7. Conclusions to confirm after #102

<!-- PENDING: device measurement #102 -->

- Did any device deliver updates in the background more often than "a few times each
  hour"? The documentation says it should not [A1].
- Did a share survive Doze with the app visible but the screen off?
- Is the measured end-to-end latency small compared with the 30 s and 90 s intervals?
- Does the adaptive policy keep its synthetic tradeoffs (fewer sends while still, worse
  after an outage) on real phones?

## 8. Sources

Official Android documentation, read on 2026-12-01:

- [A1] Background location limits (Android 8.0): https://developer.android.com/about/versions/oreo/background-location-limits
- [A2] Request location permissions: https://developer.android.com/develop/sensors-and-location/location/permissions
- [A3] Request background location: https://developer.android.com/develop/sensors-and-location/location/permissions/background
- [A4] Optimize for Doze and App Standby: https://developer.android.com/training/monitoring-device-state/doze-standby
- [A5] Foreground service types: https://developer.android.com/develop/background-work/services/fgs/service-types
- [A6] Restrictions on starting a foreground service from the background: https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start
- [A7] Changes to foreground services: https://developer.android.com/develop/background-work/services/fgs/changes
- [A8] Notification runtime permission: https://developer.android.com/develop/ui/views/notifications/notification-permission
- [A9] Android 14 behavior changes (all apps): https://developer.android.com/about/versions/14/behavior-changes-all

Project documents: `docs/srs/04-specs-location.md` (F07, F10, F24, F28, F29),
`06-technical-architecture.md` Section 6.4, `09-pervasive-computing.md`,
`12-test-plan.md` Section 12.3, `13-risks-and-limits.md`, issues #63 and #102, and PRs #204–#207.
