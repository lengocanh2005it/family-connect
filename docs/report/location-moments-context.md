# Location, Moments and Pervasive Computing

> Chapter for issues #66 and #63. Owner: Tuấn Anh (W5-T1 to W5-T3). Sources: `docs/modules/location-moments.md`, SRS Sections 4, 6.4 and 9, and the code on `main` (`cd11f131`, 24 Dec 2026).
> First draft made with an AI agent. **Tuấn Anh must check it and be able to explain it before it is submitted.** Section 6 still needs observations from real phones.

## 1. Why this is pervasive computing

An ordinary data app behaves the same everywhere. FamilyConnect changes its behaviour with the situation of the phone.

| Context | Read from | What changes |
|---|---|---|
| Movement | Speed and distance between fixes | How often the phone asks for a position and sends it |
| Battery | `BatteryManager` | Below 15%, only the longest interval is used |
| Accuracy | Reported by each fix | Above 100 m the position is marked as low accuracy, and no arrival is confirmed |
| Time | Server clock | "Live" becomes "Last seen"; shares end by themselves |
| Network | Connectivity and request results | Messages wait; cached content is shown |
| Permission | Android | Location functions stop; everything else continues |

The Context screen (F28) shows these inputs and the decision that was taken, for example the current interval and its reason. The person can therefore see why the app behaves as it does.

## 2. Sharing a position

A person chooses who may see them (the whole family or selected members) and for how long: 15 minutes, 30 minutes, 1 hour or a chosen time. The app takes a fix, creates the share on the server and sends the first sample.

```mermaid
sequenceDiagram
  participant A as Phone A
  participant S as API
  participant B as Phone B
  A->>S: start share (people, end time, command id)
  S-->>A: share id
  loop while the app is open
    A->>S: sample (position, accuracy, capture time, sequence number)
  end
  B->>S: who can I see?
  S->>S: membership, audience, expiry, freshness
  S-->>B: only permitted positions, with age and accuracy
  A->>S: stop
  B->>S: who can I see?
  S-->>B: A: sharing off, no position
```

- **The server decides on every read.** After a stop, an expiry or a removal, the position is no longer returned, not even the last one.
- **Expiry needs no message.** The server compares the end time with its own clock, so a share ends even if phone A is switched off.
- **Old samples cannot win.** A sample with a lower sequence number than the stored one is ignored.

## 3. Freshness: never pretend to know

A marker on a map looks like the present, even when it is ten minutes old. The server therefore classifies every position by the time at which it **received** it, because the clock of a phone can be wrong.

| State | Rule | On screen |
|---|---|---|
| Fresh | Received at most 2 minutes ago | "Live", full colour |
| Stale | Older, but the share is still active | "Last seen" with the age, faded |
| Unknown | No sample yet, or an impossible time | No marker |
| Sharing off | Stopped, expired or never shared | No marker |

Low accuracy (worse than 100 m) is a separate flag. The viewer's phone also ages the position between two loads, so a phone that has lost its own network does not keep showing "Live". The app never guesses why a position is old: it does not say "GPS off" or "app closed".

## 4. Adaptive updates (F29)

Sending every few seconds costs battery; sending rarely gives a wrong picture. The work went in steps, and each step was compared with a fixed interval of 30 seconds.

1. **Interval by situation.** 15 s when moving, 30 s by default, 90 s when still or when the battery is low. The longest interval stays below the 2-minute freshness limit. This is still used with approximate location.
2. **Send on change.** With precise location the app sends when something happened: started or stopped moving, moved more than 50 m, or turned by more than 45 degrees. Otherwise it sends after 90 s.
3. **Ask less often.** When the person has been still for two minutes, the app stops asking for positions and checks again when the next send is due.

The rules are plain Kotlin classes without Android code. The same classes run in the app and in a simulator that replays journeys, so the result can be repeated.

**Send on change, compared with the fixed interval.** Number of sends / position error that 95% of the time is not exceeded (P95):

| Synthetic journey | Fixed 30 s | Send on change |
|---|---|---|
| Steady travel | 11 / 280 m | 21 / 140 m |
| Stop and start | 13 / 136 m | 19 / 65 m |
| Network outage | 11 / 396 m | 17 / 342 m |
| Missing fixes | 9 / 135 m | 13 / 132 m |
| Standing still | 11 / 7 m | 4 / 7 m |

While moving, the app sends more and is more accurate. While still, it sends about a third as often and loses nothing.

**Asking less often, compared with asking every 5 s.** Means of 10 simulated runs:

| Synthetic journey | Positions requested | Time with location requested | P95 error |
|---|---|---|---|
| Still, 15 min | 180 → 25 | 901 → 206 s | 10 → 9 m |
| Walk with rests | 274 → 100 | 1371 → 1065 s | 45 → 56 m |
| Drive with rests | 274 → 125 | 1371 → 1189 s | 133 → 205 m |
| City drive | 120 → 58 | 601 → 601 s | 134 → 142 m |

Two results are worse. After a long rest the app can need up to 103 s to notice that the person left, which explains the larger error of the drive. In the city drive, 14 of 20 short stops were not reported at all, against 3 of 20 when asking every 5 s.

**How far these numbers go.** The journeys are synthetic. The limits were fixed before each evaluation run. The first run of step 3 failed; a two-minute waiting time was added, one criterion was relaxed by a team decision, and a second run on new random seeds passed. Two small fixes for low battery came after that run. Fewer requests are **not** a measurement of battery use, and nothing here was measured on a phone. <!-- PENDING: F29 on real devices (Huy, Tuấn Anh, #102) -->

## 5. Places, check-in and Moments

**Check-in** says "I am here" without sharing a position over time. A person picks a saved place and taps Check in. The server marks it verified only if the fix is inside the place's radius and accurate to 100 m or better. The phone cannot set this result. A place can be private or shared; a check-in at a private place notifies nobody.

**Moments** are posts with 1 to 10 photos, a caption, and a place only if the person switches it on for that post. Photos are uploaded first, cleaned of EXIF and GPS data, and then attached to the post. Only the author can change or delete a Moment, and only family members can open its photos. Members react and comment. Albums filter the loaded Moments by month, person and place.

Two different ideas are kept apart: a check-in is an event at a time, while the place on a Moment is a memory chosen by the author. Neither of them starts location sharing.

## 6. Limits set by Android

Rules from the Android documentation (see the references):

| Rule | Effect on this app |
|---|---|
| Since Android 8.0, an app in the background gets a position only a few times per hour | Continuous sharing cannot be promised without a foreground service |
| A foreground service that uses location must declare its type, and in general cannot be created while the app is in the background | Sharing must start while the app is visible |
| In Doze (screen off, unplugged, not moving) network access stops and WorkManager tasks wait for a maintenance window | Waiting messages can be sent later than expected |
| With approximate location, a position is accurate to about 3 square kilometres | It cannot confirm an arrival |

**Our decision.** The release build sends positions only while the app is open, and says so on the sharing bar. A foreground service that continues with a visible notification exists as a proof of concept in debug builds (F24). It was not verified on phones and is not claimed as a feature.

**Observations on real phones**

| Phone, Android version | Situation | Observed |
|---|---|---|
| TBD (#63) | App in the background for 10 minutes while sharing | TBD |
| TBD (#63) | Screen off, unplugged, not moving | TBD |
| TBD (#63) | Battery saver on | TBD |
| TBD (#63) | Time from capture on A to display on B | TBD |

No device notes from the week 1 trial (#13) were found on GitHub, so this table stays empty until somebody measures. <!-- PENDING: OS-limits observations (Tuấn Anh, #63) -->

**What the app does not promise:** a position every X seconds in the background, the reason why a phone is silent, protection against switching off permissions or uninstalling, or help in an emergency.

## 7. Design decisions

| Decision | Alternative | Reason |
|---|---|---|
| Freshness from the server's receive time | The phone's capture time | A wrong phone clock must not make a position look new |
| Shares always end | Share until stopped | Forgetting to stop is the most likely privacy accident |
| Manual check-in, verified by the server | Automatic geofencing | Needs no background location and is a clear action |
| Rules as pure functions, tested by replay | Tuning by hand on a phone | Repeatable, and failed runs are visible |
| Foreground only in the release | Background service | Not verified on devices, and more permissions to ask for |

## 8. References

1. Android Developers, [Background location limits](https://developer.android.com/about/versions/oreo/background-location-limits)
2. Android Developers, [Optimize for Doze and App Standby](https://developer.android.com/training/monitoring-device-state/doze-standby)
3. Android Developers, [Restrictions on starting a foreground service from the background](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start)
4. Android Developers, [Foreground service types](https://developer.android.com/develop/background-work/services/fgs/service-types)
5. Android Developers, [Request location permissions](https://developer.android.com/develop/sensors-and-location/location/permissions)

Read on 24 December 2026.
