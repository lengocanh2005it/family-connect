# The Android App

> Chapter for issue #66. Owner: Huy (W5-H1). No Android walkthrough note exists (#59), so this draft was written with an AI agent directly from the code on `main` (`cd11f131`, 24 Dec 2026).
> **Huy must check it and be able to explain every section before it is submitted.** Paths are under `app/app/src/main/java/com/familyconnect/app/`.

## 1. Structure

The app is one Gradle module of about 250 Kotlin files, for Android 8.0 (API 26) and later, compiled for API 35. Packages follow the layers, and the screens inside `ui/` follow the features.

| Package | Contains |
|---|---|
| `ui/` | One package per feature: screen, ViewModel, UI state. `ui/common/` holds the shared components and theme |
| `repository/`, `api/` | Repositories and Retrofit services; they turn DTOs into app models |
| `core/` | What outlives a screen: session, network, cache, outbox, realtime, location, drafts |
| `di/` | Hilt modules that bind interfaces to implementations |

```mermaid
flowchart TD
  S["Screen (Compose)"] -->|"events"| V["ViewModel"]
  V -->|"StateFlow of UI state"| S
  V --> R["Repository"]
  V --> L["LocationSharingController"]
  R --> C[("Room cache")]
  R --> N["Retrofit service"]
  V --> O["Outbox"]
  O --> C
  O --> N
  W["WorkManager: OutboxWorker"] --> O
  H["RealtimeClient"] -->|"something changed"| V
```

Data flows one way. A screen draws the state and sends events; the ViewModel is the only place that changes the state. Because ViewModels depend on interfaces, their logic is unit-tested on the JVM with fake repositories.

There is one Activity. `AppNavHost` shows the sign-in screens or the signed-in part according to the session state, and `ConnectNavHost` holds the signed-in screens, starting at the map.

## 2. Session and network

Two HTTP clients exist. The public client serves sign-in and registration. The authenticated client adds the access token, **only to requests for the API's own origin**, so the token cannot leak to another host.

When the server answers `401`, `BearerAuthenticator` asks `AuthSession` for a new token and repeats the request once.

- **One refresh at a time.** Several requests can fail together. They all wait for the same refresh, because the server accepts each refresh token only once.
- **A network failure is not a sign-out.** If the refresh cannot reach the server, the session is kept.
- **No mixing of accounts.** Every token carries a local session number. A request that was started before a sign-out is rejected and is never sent with the next user's token.

Tokens are stored in the app's private storage and are excluded from cloud backup and device transfer. They are not encrypted with the Android Keystore, so on a rooted phone they could be read. Signing out deletes the tokens and the whole local cache.

If the server answers `426`, the installed version is too old and the app shows a blocking update screen, with a way to view the cached data.

## 3. Location and permissions

The app declares only the two foreground location permissions, approximate and precise. It asks when the person uses a location function, after a screen that explains why. It never requests background location.

| Situation | What the app does |
|---|---|
| No permission | The map, chat, Moments and family screens still work |
| Approximate only | Sharing works; the position is shown as approximate |
| Permission removed during a share | The share is stopped and the reason is shown; it never restarts by itself |
| Permission denied for good | "Open Settings" is offered, and Settings opens only when it is tapped |

`LocationSharingController` owns the life of a share: inactive, starting, active, stopping. The state is saved on the phone, so after a restart the app asks the server whether the share still exists. It continues a share only after that, and never creates one by itself. A stop takes effect on the phone at once, and is repeated until the server confirms it. How often a position is sent is described in the chapter on location.

The map uses MapLibre with OpenStreetMap data from OpenFreeMap, which needs no API key. Its style is stored in the app and shows roads in grey, with parks, water and place icons in colour, in 2D or 3D. If the map cannot load, a fallback panel offers a retry. The route to a member is drawn in yellow; its road shape comes from the public OSRM server, which receives the two positions (limits chapter, L13).

QR codes are scanned with the Google code scanner, and existing photos are chosen with the Android Photo Picker. Neither needs a camera or storage permission in our app.

## 4. Working offline

### 4.1 Cache

Room stores families, members, conversations, messages, Moments, drafts and the outbox. A repository answers from the cache while the copy is young (one minute for messages, two for Moments, five for families and members). When it is older, the repository asks the server; if there is no answer within three seconds, the cached copy is shown.

**Positions of other members are deliberately not cached in Room.** After a restart without a network the map shows no old markers. Photos are not written to disk either, so the server decides on every load whether the person may still see them.

### 4.2 Outbox

Text, photo and help messages, Moments and "Arrived" check-ins go through an outbox, a table in the same database.

```mermaid
stateDiagram-v2
  [*] --> QUEUED: saved with its key, before any request
  QUEUED --> SENDING: claimed
  SENDING --> SENT: server accepted
  SENDING --> QUEUED: no network or server error
  SENDING --> FAILED: 8 attempts, or app too old
  FAILED --> QUEUED: person taps Retry
  SENT --> [*]: removed after 24 hours
```

- **Saved first, sent second.** If the process dies between the two, nothing is lost.
- **The key never changes.** It is created once per message and sent with every attempt, so the server stores one copy even if its first answer was lost.
- **WorkManager continues the work** when a network is available, also after the app was closed, with a growing delay that starts at 15 seconds.
- **A refusal ends the attempts.** If the server says that the person has left the family, the app removes what was still waiting for it.
- **Each entry has an owner**, so a message written by one account can never be sent by another account on the same phone.

A location snapshot in chat is not queued, because a position that arrives an hour later would mislead the reader.

### 4.3 Leaving a family

When the server answers `404` for a family, the app deletes that family's cached data, drafts and waiting messages. A counter protects this step: every write to the cache must name the counter value at which it started, and a purge raises the counter. A slow answer that arrives after the purge is therefore dropped and cannot put the data back.

## 5. Real-time updates

`RealtimeClient` keeps one WebSocket open while the person is signed in and the app is on screen. A frame says only that something changed. The open screen then fetches again through REST, and frames that arrive within 300 ms cause one fetch. After a lost connection the client waits 1 second, then doubles the wait up to 60 seconds, and adds up to 25% at random so that phones do not all return in the same second. After every reconnect the open screens fetch again, which covers what was missed.

## 6. Interface

All screens share one theme and one set of components for buttons, rows, empty states, dialogs and messages. A screen that loads data has four outcomes: loading, content, empty and error. An error keeps the content that is already shown.

The whole app exists in English and Vietnamese (F30). It follows the phone's language until the person chooses one, and Android Lint, which runs in CI, reports a text without a translation as an error. The server's English error text is never shown.

Checked so far: many screens in both languages on an emulator, and some at 200% text size. **Not checked:** TalkBack, animations switched off, and every screen in both languages.

## 7. Design decisions

| Decision | Alternative | Reason |
|---|---|---|
| One module, packages by layer and feature | Many Gradle modules | Four people and three weeks; module borders would cost more than they give |
| Outbox in Room | Retry in memory | The message must survive a killed process |
| Positions are not cached | Show the last known markers offline | An old position without its context is easy to misread |
| Hint, then REST | Data inside the WebSocket frame | One place checks access |
| No background location | Continuous sharing | Consent and battery, and the system limits it anyway |

## 8. Known limits

- The app does not use the API's change feeds yet; it fetches the newest page again.
- Moments are made with the camera only; existing photos can be sent in chat but not posted.
- The layout is portrait only.
- The database upgrade from the previous version is tested on an emulator, not for every older version on a phone.
