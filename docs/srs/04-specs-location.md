# 04. Functional Specifications: Location (F04–F10, F23–F27)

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
