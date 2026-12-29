# Android location limits and update evidence

FamilyConnect, task #6 · W5-T1 and W5-T2

The release app publishes session locations while visible. The repository contains synthetic send comparisons and a Context timing implementation. **Nothing in this report was measured on a real phone.** No notes from the week 1 device trial (W1-H5) were found, and no latency log was recorded. The report therefore separates three things: what the Android documentation says, what the replay on synthetic journeys shows, and what was not measured.

## W5-T1 — Android constraints

- **Background location.** From Android 8.0, an ordinary background app may receive location updates only a few times per hour. FamilyConnect limits release sharing to the foreground. A session can remain active after updates stop. [Android background location limits](https://developer.android.com/about/versions/oreo/background-location-limits)
- **Doze.** A stationary, unplugged phone with its screen off can enter Doze. Android suspends ordinary network access and defers scheduled work until maintenance windows. Screen-off time alone cannot establish that Doze was active. [Doze and App Standby](https://developer.android.com/training/monitoring-device-state/doze-standby)
- **Foreground service.** The F24 debug prototype uses a visible notification. Android requires the location service type and appropriate permissions. Apps targeting Android 12 or later generally face restrictions on starting foreground services from the background. Location also has while-in-use permission restrictions. The prototype still requires device verification. [Service types](https://developer.android.com/develop/background-work/services/fgs/service-types) · [Background starts](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start)

### Team observations

None recorded as of 29 December 2026. The [W1-H5 plan](../srs/10-work-plan.md) called for two phones; the following situations are still to be observed:

- time to a fix and reported accuracy with Precise and with Approximate permission;
- an active share with the app in the background for 10 minutes;
- the screen off, unplugged and not moving, with the idle state verified;
- battery saver on.

The app was designed from the documented rules above, so it does not depend on a favourable result: the release build sends only while the app is open.

### Accepted limitations

FamilyConnect promises no continuous background tracking, fixed refresh deadline, instant arrival detection or emergency response. Permission withdrawal, uninstalling, poor fixes and lost connectivity can interrupt sharing. A stale position cannot establish why updates stopped. The server uses receipt time for freshness and enforces expiry independently of the sender. The two-minute freshness threshold describes sample age. [Risks and limits](../srs/13-risks-and-limits.md)

## W5-T2 — F28 timing: method, not measured

Settings → Context shows the user's own server readings. [ContextScreen.kt](../../app/app/src/main/java/com/familyconnect/app/ui/context/ContextScreen.kt) retains up to three distinct receipt times per share. It records the local wall clock after awaiting a Compose frame. This approximates display time on the Context phone. Measuring a recipient’s map requires a separate timestamp on that phone.

For each sample, subtract capture time from server receipt time, then subtract receipt time from display time. Total latency runs from capture to display. Record clock offsets before interpreting cross-device differences.

No measurement was made, so the project states no latency figure. A valid one needs the three timestamps of each sample, both phone models and Android versions, the build, permission, motion, accuracy, battery, network and clock offsets.

## W5-T2 — F29 send counts

The #47 policy targets 15 seconds while moving, 30 seconds by default and 90 seconds when stationary or below 15% battery. Precise foreground sharing can use event-triggered publication. Record the active policy from Context before comparing runs.

The [F29 evaluation](../srs/04-specs-location.md) replayed the same seven synthetic #98 observation fixtures under each policy. Counts below are sends per fixture. The outage and missing-fix rows include the corresponding simulated disruptions.

| Synthetic conditions | Fixed 30 s | Adaptive #47 | Event-triggered |
|---|---:|---:|---:|
| Steady travel | 11 | 21 | 21 |
| Turn | 11 | 21 | 21 |
| Stop and start | 13 | 15 | 19 |
| Missing fixes | 9 | 18 | 13 |
| Outage with delay | 11 | 11 | 17 |
| Stationary with jitter | 11 | 4 | 4 |
| Stationary with offset | 11 | 4 | 4 |

The interval policy reduced sends in both stationary fixtures and increased them during steady travel. These counts cannot establish energy savings.

[AdaptiveUpdateLoopTest.kt](../../app/app/src/test/java/com/familyconnect/app/core/location/AdaptiveUpdateLoopTest.kt) separately expects seven adaptive sends against a calculated baseline of 19, approximately 63.2% fewer. The fake clock advances in five-second steps over 600 seconds at 0.2 m/s, 10 m accuracy and 80% battery. The baseline spans the first through last recorded send. [Module notes](../modules/location-moments.md)

### Device comparison: not measured

F29 was not compared on real phones (#102). A fair comparison uses matched foreground sessions, counts server-confirmed sends over equal windows, applies the same first-send rule to both runs, and distinguishes an actual fixed-interval run from the calculated baseline. The Context screen can export its log without coordinates for this purpose. Until then, the replay counts above are the only evidence, and they say nothing about battery use.
