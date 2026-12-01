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

**Exceptions:** location denied, GPS timeout, network error after the fix, the share is revoked, duplicate upload request.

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

**Purpose:** experiment with automatically detecting entry to and exit from a declared area.

**Main flow:** (1) The user explicitly enables the feature with a place and a radius; (2) the app registers a geofence; (3) it receives a transition when the OS delivers one; (4) store the event and show the source `GEOFENCE`; (5) a switch to turn it off.

**Exceptions:** missing background location, battery optimization, geofence not triggered, GPS error, reboot, delay.

**Done when:** it only becomes core after a real-device proof of concept and an accepted latency; it never claims instant or absolutely accurate events; if it is not implemented, F09 still handles check-in.

## F24 — Background Sharing via Foreground Service (P2 — PoC)

**Purpose:** experiment with a user explicitly enabling sharing that keeps going after leaving the app screen.

**Main flow:** (1) The user starts a session while the app is visible; (2) explain the ongoing notification and the permissions needed; (3) start a location foreground service the way the platform requires; (4) send updates when the OS allows; (5) an easy-to-find Stop button, and the session ends by itself.

**Exceptions:** service stopped by the OS, app force-stopped, permission revoked, battery saver/Doze, Android version restrictions.

**Done when:** it is tested on the target devices and Android versions; the service is never started arbitrarily from the background; background location permission is not requested silently for the MVP.

## F25 — Battery Level on Member Card (P2)

**Purpose:** help a viewer understand why a location may be stale: the other phone may be low on battery.

**Main flow:** (1) The sharer's app reads the battery level from `BatteryManager` (no permission needed); (2) it sends an optional `batteryPct` (integer 0–100) with each location sample; (3) the server stores it on the sample and returns it with `GET /families/:id/locations`; (4) the member card shows the level and, below 15%, a soft hint.

**Exceptions:** an older app build does not send the field; the value is out of range; the share is stopped or expired.

**Done when:** the field is optional and adding it does not break `/v1` (Section 6.7); a value outside 0–100 is rejected with 400; the level is visible only to recipients of the active share and follows the sample's retention; the UI shows it as "as of the last update", never as a live reading, and never raises an alert or notification from it.

## F26 — "Arrived" One-tap Check-in + Chat Message (P2)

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

### F29 replay experiment (#98)

**Purpose:** compare send policies on the same synthetic journey without a phone, a server or real data. It is evaluation tooling in the unit-test source set, not a production feature.

**Input:** a trace in relative monotonic time. Each row holds the ground-truth position and, separately, what the phone observed: position, OS accuracy (68% radius), optional speed and provider, or nothing for a missing fix. Network events mark outage windows (the send fails at once) and delay windows (the send arrives later). Rows with a non-finite or out-of-range coordinate, a non-positive accuracy, partial observation columns or a time not after the previous row are rejected with the row number. Fixtures use synthetic coordinates only (around 0.5, 0.5 at sea) and are seeded, so the same fixture, configuration and seed give identical results.

**Model:** the policy under test asks for a fix, sees it (or its absence) and decides whether to send it and when to ask again. Production policies are plugged in through thin adapters, never re-implemented. The receiver holds the delivered sample with the newest capture time; a delayed older sample never replaces a newer one.

**Metrics:** on a 1-second grid from the trace start to its end (each tick weighs 1 s): fix requests, usable fixes, attempted, delivered and failed sends; seconds before the first delivery (unknown, reported separately and excluded from the statistics below); seconds where the held sample is older than 120 s (stale); nearest-rank median and P95 of the distance from the held sample to the truth; median, P95 and maximum of the held sample's capture age. The denominator for error and age is the number of ticks with a held sample.

**Limits:** replaying a dense trace tests send decisions over a fixed observation stream. It is not evidence about battery, about real GPS behaviour, or that sparse acquisition detects motion as well as dense acquisition; those belong to the real-device measurement (#102).

### F29 movement estimator (#99)

**Method:** a constant-velocity Kalman filter per axis in a local east/north frame (`MovementEstimator`), fed with actual fixes and weighted by their OS accuracy (taken as 1.5 σ), followed by a STATIONARY / MOVING / UNKNOWN state machine with hysteresis. Kalman filtering is an established method; the team's contribution is the implementation, the parameters and their evaluation. The estimate is an internal decision input: published samples keep their own position, capture time and OS accuracy, and server freshness is unchanged.

**Frozen initial parameters** (`MovementConfig`): process noise 0.05 m²/s³; MOVING at ≥ 1.0 m/s, STATIONARY at ≤ 0.8 m/s, in between the current evidence continues; evidence must hold for 3 fixes and 10 s (moving) or 30 s (stationary); fixes worse than 50 m are never evidence; an innovation above χ² 13.8 is an outlier and 3 in a row re-initialise the filter; no fix for 150 s, an invalid filter state or a re-initialisation returns UNKNOWN. Invalid, duplicate and out-of-order fixes are ignored with a reason.

**Replay check** (synthetic fixtures, observing every 1, 15 or 30 s): stationary jitter with an 80 m outlier reaches STATIONARY once and never MOVING; stop-and-go gives STATIONARY → MOVING → STATIONARY → MOVING, starting within 15 s + 3 fixes and stopping within 35 s + 3 fixes of the true change. An abrupt stop from driving speed re-initialises the filter (UNKNOWN) before it re-learns. Context-screen integration waits for #186 (F28).

### F29 event-based sending (#100)

**Policy** (`EventSendPolicy`, frozen in `SendConfig`; first match wins): (1) nothing acknowledged yet → send the first fix; (2) last attempt under 5 s ago, or under 15 s after a failed one → hold; (3) 90 s since the last acknowledged fix → send (heartbeat, even a poor fix); (4) accuracy worse than 50 m → hold; (5) started moving, or stopped after moving → send; (6) moved more than 50 m and more than both accuracies together → send; (7) moving and turned more than 45° over at least 15 m → send; (8) hold. Every decision has a coordinate-free reason.

**Semantics:** the shared state moves only on an acknowledged send; a failed send is dropped and a newer fix is tried later, so an old fix is never resent as current and its capture time is never refreshed. A new controller is created for every share, and stopping or expiry cancels the loop. The 90-second cap is a best-effort scheduling target; server freshness and access checks are unchanged. In this slice fixes are observed every 15 s (controlled acquisition), and the loop does not know the fix the start flow sent, so it sends its own first fix after 15 s.

**Switch:** `ShareSessionModule.shareSendMode()` returns `FIXED_INTERVAL` (default, the 30 s baseline) or `ADAPTIVE`. #47's 15/30/90 policy joins the replay through `IntervalReplayPolicy` when it lands.

### F29 adaptive acquisition (#101)

**Decision** (`AcquisitionPolicy`, separate from the send decision; frozen in `AcquisitionConfig`): MOVING asks for a fix every 15 s, UNKNOWN (or a missing fix) every 30 s, STATIONARY every 90 s. A stationary fix more than 30 m plus its accuracy from the previous fix probes at 15 s until the estimator confirms or rejects movement. The wait is capped at 90 s and never passes the heartbeat deadline (90 s after the last acknowledged fix), so observation is never switched off while the session is active in the foreground. The fused priority stays high: every stationary observation is also a heartbeat send, and a coarse fix there would degrade what the receiver sees.

**Diagnostics:** the controller counts fix requests, returned fixes, attempted and acknowledged sends, and keeps the cadence reason and last send reason, without coordinates. A request or callback is not a hardware GPS activation and fewer sends are not proof of energy saving.

**Lifecycle:** stop, server expiry and leaving the foreground cancel the loop, including a fix request still waiting for its callback. No background permission or foreground service is added.

**Replay versus closed loop:** the replay samples a dense synthetic trace at the requested times, so it shows the send and age trade-off of a sparser cadence but not how real sparse acquisition behaves (first-fix delay, provider warm-up, Doze). That evidence comes from #102.

**Real-device check (#102):** with `shareSendMode()` set to `ADAPTIVE` and a debug build, start a 30-minute share; (1) keep the phone still 5 minutes, (2) walk 5 minutes with a turn, (3) stop 5 minutes, (4) turn on airplane mode for 2 minutes, (5) stop the share. Record from the coordinate-free log the time of every fix request, callback, send attempt and acknowledgement, and check: requests slow to about 90 s while still and recover to 15 s within a few fixes of walking; no gap between acknowledged sends exceeds about 90 s while online; nothing is requested or sent after stop. Repeat with the fixed baseline for the same route.
