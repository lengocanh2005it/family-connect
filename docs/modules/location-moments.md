# Location & Moments Module Walkthrough

## 1. Purpose and Scope

The Location & Moments module supports location sharing with explicit consent and the preservation of everyday family memories. Location provides time-limited sharing with clear indicators of accuracy and freshness. Moments provides a private space for family members to share posts, photos, remembered times, and optional places, and to interact with one another.

| Feature | Implementation scope |
|---|---|
| F04–F07 | Location permissions, family map, explicit sharing, periodic updates, and stopping a share. |
| F08–F09 | Private and shared Saved Places, manual check-in and check-out. |
| F10 | Location freshness evaluation and presentation of reliability indicators. |
| F11–F14 | Feed, Moment creation, editing and deletion, photos, Place Tags, comments, and reactions. |
| F15 | Albums with filters by month, poster, and place applied to loaded Moments. |
| F21, F28–F29 | Caching, drafts, Moment outbox, Context screen, and adaptive location update intervals. |
| F24–F25 | Foreground service proof of concept in debug builds and optional battery percentage reporting. Release builds update while the app is in the foreground. |

The relevant specifications are [Location](../srs/04-specs-location.md), [Moments](../srs/04-specs-moments.md), [Work plan W4-T1](../srs/10-work-plan.md), and [GLOSSARY](../../GLOSSARY.md). This walkthrough describes the implementation on the `docs/w4-t1-location-moments-walkthrough` branch at the time of writing.

## 2. Architecture and Data Flow

The Android application uses Kotlin, Jetpack Compose, ViewModel, coroutines, StateFlow, and Hilt. The API uses NestJS, application/domain/infrastructure layers, and Prisma with PostgreSQL. HTTP contracts are declared in controllers and Swagger DTOs, with Swagger configuration in `api/src/configure-swagger.ts`. Corresponding JSON examples are available under `contracts/golden/`, including `family-locations.json`, `moment-create.json`, `moment-update.json`, and `moments-page.json`.

Unless otherwise stated, Android Kotlin paths are relative to `app/app/src/main/java/com/familyconnect/app/`, and API module paths are relative to `api/src/modules/`.

### 2.1. Location

```mermaid
flowchart TD
    U[Sharing Family Member] --> S[ShareLocationScreen / ShareLocationViewModel]
    S --> C[LocationSharingController]
    GPS[FusedLocationFixSource] --> C
    P[AdaptiveUpdatePolicy / BatteryLevelSource] --> C
    F[ForegroundShareUpdates / BackgroundSharing] --> C
    C <--> L[LocalActiveShareStore]
    C --> R[RetrofitLocationShareRepository]
    R --> A[LocationSharesController]
    A --> UC[Start / Publish / Update / Stop Share UseCase]
    UC --> DB[(Prisma / PostgreSQL)]
    H[HomeScreen / OpenStreetMap] <--> VM[FamilyMapViewModel]
    VM --> MR[FamilyMapRepositoryImpl]
    MR --> API[FamilyLocationsService]
    API --> FC[FamilyLocationsController]
    FC --> G[GetFamilyLocationsUseCase]
    G --> DB
    G --> FR[computeLocationFreshness]
    G --> AC[FamilyAccessPolicy]
    UC --> AC
    FR --> G
```

**Location sharing flow (F06–F07)**

1. `ui/home/share/ShareLocationScreen.kt` and `ShareLocationViewModel.kt` receive the member's choice of recipients and expiry (15/30/60 minutes, with 30 minutes as the default, or a specific date and time through `ShareExpiry.At`). `core/location/LocationSharingController.kt` exposes `startSharing()` and manages `LocationSharingState` (`Inactive`, `RestoreFailed`, `Starting`, `Active`, `Stopping`).
2. The controller obtains a `LocationFix` through `FusedLocationFixSource` and `FusedLocationSource.currentLocation()`, creates the session, and publishes the initial sample through `RetrofitLocationShareRepository`. Each session has a `commandId`, and each sample has a `clientSampleId` and `seq`.
3. `LocationSharesController` invokes `StartShareUseCase`, `PublishLocationUseCase`, `UpdateShareUseCase`, or `StopShareUseCase` according to the operation. `StartShareUseCase` validates Family Membership, recipients, and a future expiry without imposing a maximum duration. `PublishLocationUseCase` checks ownership, membership, session status, coordinate bounds, accuracy, and capture time. `PrismaLocationShareRepository` persists samples and guards their ordering during concurrent writes.
4. `ForegroundShareUpdates.kt` and `BackgroundSharing.kt` invoke `publishUpdateIfDue()` to publish scheduled updates. `stopSharing()` ends the session, and the server independently evaluates expiry even when the device stops transmitting. `LocalActiveShareStore` persists session state and pending operations to support recovery and retries.

**Location viewing flow (F05, F10)**

1. `ui/home/HomeScreen.kt` collects `FamilyMapViewModel.state` according to the lifecycle. `refreshWhileVisible()` runs while the lifecycle is `RESUMED`, waits for each load to finish, and then delays for 15 seconds. The realtime `RealtimeEvent.LocationUpdated` hint triggers another REST fetch.
2. `FamilyMapRepositoryImpl.loadMembers()` retrieves the Family and its members through `ConnectedMembersRepository.connectedFamily()`, then calls `FamilyLocationsService.locations(familyId)`.
3. `GetFamilyLocationsUseCase.execute()` checks access through `FamilyAccessPolicy.getFamilyForActiveMember()`, calls `listFamilySharesForRecipient()` to retrieve authorized sessions and samples, computes freshness, and returns `serverTime` together with location fields.
4. The repository maps DTOs to `MemberPin` objects and groups them by `userId`, prioritizing visible pins with the most recent `receivedAt`. Members without an accessible location record receive `NOT_SHARING`. The ViewModel emits `FamilyMapUiState.Loading`, `Content`, or `Error`. `HomeScreen` displays markers and the member list, and a failed load transitions the state to `Error`.

### 2.2. Moments

```mermaid
flowchart TD
    User[Family Member] --> Capture[CaptureScreen / CaptureViewModel]
    Capture --> Draft[DraftStore]
    Capture --> Upload[MomentUploadRepositoryImpl]
    Capture --> Queue[RoomMomentOutbox]
    Queue --> Worker[OutboxWorker]
    Worker --> Queue
    Queue --> Upload
    Upload --> MS[MomentUploadService]
    MS --> Media[MediaController / UploadMediaUseCase]
    Media --> San[SharpImageSanitizer]
    San --> Storage[MediaStoragePort]
    Media --> DB[(PostgreSQL)]
    MS --> MC[MomentsController / CreateMomentUseCase]
    MC --> DB
    Feed[Feed / Detail / Edit / Albums ViewModel] <--> Repo[MomentsRepositoryImpl / StateFlow]
    Repo <--> Cache[(Room CacheDao)]
    Repo --> REST[MomentsService]
    REST --> MC
    REST --> RC[ReactionsController]
    RC --> DB
```

- `CaptureScreen.kt` uses `ActivityResultContracts.TakePicture()` to capture photos. `CaptureViewModel.preparePhoto()` and `onPhotoResult()` manage the images, with support for rotation, cropping, captions, and the `Add location` option. `CaptureViewModel.post()` constructs a `CreateMomentRequest` with a stable `requestId` and the first photo's capture time (`takenAtMillis`). When `PlaceState.Attached` is present, the request includes coordinates and an optional place name.
- `submit()` encodes JPEG images, calls `MomentUploadRepositoryImpl.uploadPhoto()` sequentially, and retains the returned media IDs. `createMoment()` persists the exact submission payload in the draft before calling the creation API. On `ApiError.Network`, `queue()` transfers the data to `MomentOutbox` when it can be retried safely.
- `UploadMediaUseCase` validates access, size, and format, then sanitizes images through `SharpImageSanitizer`. `CreateMomentUseCase` checks membership, validates the data and Media Object ownership, and deduplicates creation by the author/requestId pair. The resulting Moment references the uploaded media.
- `FeedViewModel` calls `MomentsRepositoryImpl.refresh()` and `loadMore()`. The repository maintains `StateFlow<List<Moment>>` and `nextCursor` and maps `MomentDto` through `toMoment()`. `MomentDetailViewModel` handles interactions and comment loading, `EditMomentViewModel` supports post updates, and `AlbumsViewModel` derives filtered views from the shared Moment list.
- `FeedScreen`, `MomentDetailScreen`, `EditMomentScreen`, and `AlbumsScreen` consume their respective states. `MediaImage.kt` handles image rendering and unavailable images. Coil builds requests to `/v1/media/{id}` with both memory and disk caching disabled for private media, allowing the server to perform access checks on image requests.

### 2.3. Main API Endpoints

All routes in the following table use the `/v1` prefix.

| HTTP method and route | Android client | Controller / use case |
|---|---|---|
| `POST /shares` | `LocationShareService.create()` | `LocationSharesController` / `StartShareUseCase` |
| `PUT /shares/{id}/location` | `LocationShareService.publish()` | `PublishLocationUseCase` |
| `PATCH /shares/{id}` | `LocationShareService.update()` | `UpdateShareUseCase` |
| `POST /shares/{id}/stop` | `LocationShareService.stop()` | `StopShareUseCase` |
| `GET /families/{id}/locations` | `FamilyLocationsService.locations()` | `FamilyLocationsController` / `GetFamilyLocationsUseCase` |
| `POST /me/sharing/stop-all` | `RetrofitLocationShareRepository.stopAllSharing()` | `PrivacyController` |
| `GET/POST /families/{id}/places`, `GET/PATCH/DELETE /families/{id}/places/{placeId}` | `PlacesRepository.kt` | `SavedPlacesController` |
| `GET/POST /families/{id}/checkins` | `PlacesRepository.kt` | `SavedPlacesController` |
| `POST /families/{id}/media` | `MomentUploadService.upload()` | `MediaController` |
| `GET /media/{id}` | `MediaImage.kt` | `MediaController` / `GetMediaStreamUseCase` |
| `POST /families/{id}/moments` | `MomentUploadService.create()` | `MomentsController` / `CreateMomentUseCase` |
| `GET /families/{id}/moments` | `MomentsService.list()` | `ListFamilyMomentsUseCase` |
| `PATCH/DELETE /moments/{id}` | `MomentsService.update()/delete()` | `UpdateMomentUseCase` / `DeleteMomentUseCase` |
| `GET/POST /moments/{id}/comments` | `MomentsService.comments()/addComment()` | `ListMomentCommentsUseCase` / `CreateCommentUseCase` |
| `PATCH/DELETE /comments/{id}` | `MomentsService.editComment()/deleteComment()` | `UpdateCommentUseCase` / `DeleteCommentUseCase` |
| `PUT/DELETE /moments/{id}/reaction` | `MomentsService.setReaction()/removeReaction()` | `ReactionsController` |

## 3. Key Design Decisions

### 3.1. Maps and Location Permissions

`app/gradle/libs.versions.toml` declares MapLibre Native Android (`org.maplibre.gl:android-sdk-opengl`) version `13.5.4`. `OpenStreetMap.kt` integrates `MapView` into Compose, supports 2D and 3D modes with a `FillExtrusionLayer` for buildings, and uses the style in `app/app/src/main/res/raw/osm_style.json`, with `https://tiles.openfreemap.org/planet` as its vector source and OpenFreeMap glyphs and icons. The style colours main roads, parks, water, hospitals and schools, and shows named places with an icon and a text colour for their kind. `CaptureMiniMap.kt` also uses MapLibre for the Moment preview map. This design separates the base map from Family Connect's private location data. Member markers and accuracy areas are rendered on the device from API data. `MapFallbackPanel.kt` provides a fallback interface and retry action when the map is unavailable.

`FusedLocationSource` obtains locations through Google Play services. Precise location permission selects `PRIORITY_HIGH_ACCURACY` and `GRANULARITY_FINE`, while approximate permission selects `PRIORITY_BALANCED_POWER_ACCURACY` and `GRANULARITY_COARSE`. The request sets `maxUpdateAgeMillis = 0` and a duration of 15 seconds. Location permission is handled in the context of the relevant action, and other Moments functionality remains available when location permission is absent. [Map integration documentation](../../app/README.md).

### 3.2. State Management and Consistency

- `FamilyMapViewModel` uses the sealed `FamilyMapUiState` and `SavedStateHandle` to retain `selectedUserId`. `LocationSharingController` maintains a shared `StateFlow<LocationSharingState>` and uses mutexes to protect publishing, state transitions, and consent operations.
- `CaptureUiState` is a data class combining the sealed states `PlaceState` and `PostState`. `FeedViewModel` combines data from `MomentsRepository.moments`, loading state, and the outbox. `MomentsRepositoryImpl` uses a mutex for refresh and pagination and a generation counter to prevent responses from an old session from updating the current state.
- The feed uses cursor-based pagination. The server defaults to 20 items per page, with a maximum of 100, as defined in `moment-rules.ts`. The repository deduplicates Moments by ID when appending pages. `setReaction()` applies optimistic updates, restores the previous reaction state on failure, or removes a Moment that returns 404. The backend enforces one reaction per Profile per Moment and supports changing or removing it.

### 3.3. Offline Behavior and Storage

| Data | Current mechanism |
|---|---|
| Family Member locations | `FamilyMapRepositoryImpl` calls REST directly and uses in-memory state during loading. On failure, `FamilyMapViewModel` emits `Error`. This repository has no Room table for marker caching. |
| Profile's own ShareSession | `LocalActiveShareStore` persists the session, pending sample, and pending operations. During recovery, `reconcileWithServer()` checks the server through `ownShareStatus()`. Unconfirmed stop operations are persisted for retry. |
| Feed | `MomentsRepositoryImpl` reads and writes Room through `CacheDao` and `CachePolicy`, scoped by family. `MOMENTS_TTL_MS = 2 * 60_000L` applies when restoring the cache upon entering a different family context. Refreshes within the same family call REST. Network failures can preserve the loaded feed, while a family-level 404 triggers cache purging. |
| Moment drafts | `CaptureViewModel` uses `DraftStore` and `SavedStateHandle` to retain photo data and unconfirmed creation payloads. Ordinary draft recovery restores location in the off state, requiring the member to enable Add location again to attach coordinates. |
| Pending Moments | `RoomMomentOutbox` stores `QueuedMoment` and photo information. `OutboxWorker` and `WorkManagerOutboxScheduler` handle retries when connectivity is available. `FeedViewModel` provides retry and discard actions for failed posts. |

The backend also exposes `GET /families/{id}/moments/changes` through `MomentChangesController` and `SyncMomentsUseCase`, supporting cursors and tombstones. The current Android feed uses `MomentsService.list()`. Integration of the changes endpoint into this feed flow remains pending.

### 3.4. Access Control, Idempotency, and Retention

- **Location.** The session owner chooses an audience of `FAMILY` or `RECIPIENTS`. The server filters data by active Family Membership, audience, and expiry. Outsiders receive 404. `PublishLocationUseCase` returns 410 for revoked or expired sessions. Samples with a duplicate `clientSampleId` or `seq` less than or equal to `lastSeq` are ignored with a 204 response. `StartShareUseCase` handles command ID retries and returns 409 if the family or expiry differs from the original command.
- **Stop all sharing.** This operation is Profile-scoped under [ADR 0008](../adr/0008-profile-wide-location-sharing-controls.md) and applies to sessions from other devices. Auth Sessions and ShareSessions have independent lifetimes. The client persists an unconfirmed command ID and blocks new local shares while stop-all is pending.
- **Moments.** The API requires active membership and permits only the original poster to edit or delete a Moment and only the comment author to edit or delete a comment. E2E tests verify 404 for outsiders and 403 for unauthorized edits by other family members. Posts and comments use soft deletion. The `clientCommentId` supports retries of the same comment content, and `requestId` prevents duplicate post creation.
- **Media.** `UploadMediaUseCase` uses `SharpImageSanitizer`. Accepted formats are JPEG, PNG, and WebP, with a 10 MiB input limit, a maximum decoded image size of 40 million pixels, and a maximum dimension of 16,384 pixels (`media-format.ts`, `sharp-image-sanitizer.ts`). Sanitization removes embedded metadata, including EXIF and GPS tags. `GetMediaStreamUseCase` performs access checks according to Moment or chat attachment rules and the rules for unattached media. Storage is abstracted through `MediaStoragePort`, with local and Azure Blob implementations.
- **Retention.** `LocationRetentionWorker` deletes samples whose `receivedAt` is older than 24 hours, materializes ShareSession expiry, and retains session tombstones to preserve idempotency. `OrphanMediaCleanupWorker` removes unreferenced media after the 24-hour retention window. Media still linked to soft-deleted Moments is preserved, but only its uploader can still open it. The rationale is documented in [ADR 0009](../adr/0009-location-retention-and-orphan-media-cleanup.md).

### 3.5. Saved Places and Check-ins

`SavedPlacesViewModel` manages loading, creating, and deleting Saved Places. `CheckInViewModel` manages the timeline, pagination, and `submit(placeId, type, precise)`. Both ViewModels use `PlacesRepository` (`RetrofitPlacesRepository`) to send requests to `SavedPlacesController` and `SavedPlacesService`. Private places are visible within the creator's scope, while shared places are visible to active Family Members. A check-in is a `MANUAL` event with type `IN` or `OUT`.

The backend uses `verifyCheckin()` from `saved-place.ts` and the logic in `place-proximity.ts` to compare Haversine distance against the place radius and require accuracy of 100 m or better for verified arrival. Without a suitable fix, the result is `UNVERIFIED`. A Manual Check-in records an explicit arrival or departure event, while a Moment's Place Tag represents a remembered place chosen by its poster.

## 4. Location Freshness (F10)

### 4.1. Definition and Server-Side Rules

Freshness evaluates how recently the API accepted a location sample within a ShareSession. `api/src/modules/location/domain/location-freshness.ts` defines the pure function `computeLocationFreshness(input)` with `now`, `session`, and `sample`. `Clock.now()` provides server time. Sample age is calculated in milliseconds using `now.getTime() - sample.receivedAt.getTime()`.

| Priority | Condition | Result |
|---|---|---|
| 1 | Session is inactive (revoked or `now >= expiresAt`) | `SHARING_OFF`, `accuracyLow = false` |
| 2 | Session is active and no sample exists | `UNKNOWN`, `accuracyLow = false` |
| 3 | `capturedAt - now > 300,000 ms` (5 minutes) | `UNKNOWN`, with the accuracy flag still evaluated |
| 4 | Valid sample with age `<= 120,000 ms` (2 minutes) | `FRESH` |
| 5 | Valid sample with age `> 120,000 ms` | `STALE` |

`accuracyLow` is an independent flag, set to `true` when `accuracyMeters > 100`. At exactly 100 m, the flag is false. `capturedAt` is reported by the device and is used to identify implausible timestamps. `receivedAt` is assigned by the server upon sample receipt. `PublishLocationUseCase` rejects a `capturedAt` more than five minutes in the future with a 400 validation error. Out-of-order and duplicate samples are handled using `seq` and `clientSampleId`.

For a synthetic example, assume an active ShareSession receives a sample at 10:00:00. At 10:02:00, the sample is still `FRESH`. At 10:02:00.001, it becomes `STALE`. If the ShareSession expires at 10:01:30, the result at 10:02:00 is `SHARING_OFF`, and the API returns null for sample fields, including coordinates, accuracy, capture/receive time, and battery percentage.

### 4.2. Android Presentation

`FamilyMapRepositoryImpl` adjusts `receivedAt` using the difference between `serverTime` and `clock.instant()` at fetch time. In `model/MemberPin.kt`, `freshnessAt(now)` downgrades `FRESH` to `STALE` when the sample age exceeds two minutes and preserves other server-reported freshness states. If `receivedAt` is missing, the function preserves `FRESH`. `HomeScreen` re-evaluates pins through `MemberPin.at(now)` and `rememberTickingNow()` (30 seconds by default). `OpenStreetMap.kt` also updates its time reference every 15 seconds.

| Freshness | Label in `FreshnessBadge.kt` | Marker |
|---|---|---|
| `FRESH` | Live (green) | Visible when both coordinates exist, opacity 1 |
| `STALE` | Last seen (amber) | Visible when both coordinates exist, opacity 0.7 |
| `UNKNOWN` | Locating | Hidden |
| `SHARING_OFF` | Sharing off | Hidden |
| `NOT_SHARING` | Not sharing | Hidden. Android derives this state from the Family Member list. |

`MemberPin.showsOnMap` requires coordinates and either FRESH or STALE. `statusLine()` and `markerAgeLabel()` display the sample age based on `receivedAt`. When accuracy is available, `isLowAccuracy` checks the server flag or an accuracy value greater than 100 m. `OpenStreetMap` renders accuracy areas when suitable data is available. The presentation communicates the last update time and sharing state. The precise cause of an old sample, such as network loss, disabled GPS, or an OS-stopped process, may be unknown.

## 5. F29 — Adaptive Update Interval

F29 adjusts the time between location transmissions based on speed, battery level, and fix accuracy to reduce the number of transmissions when circumstances allow. The SRS proposes intervals of 15, 30, and 90 seconds, with a cap of 90 seconds. The maximum interval leaves a 30-second margin within the 120-second freshness window when updates are successfully delivered on schedule.

### 5.1. Policy Function

`core/location/UpdatePolicy.kt` defines `UpdateContext(speedMps, batteryPct, accuracyM)`, `UpdateDecision(interval: Duration, reason: String)`, and `UpdatePolicy.next(context)`. `FixedUpdatePolicy` returns 30 seconds with reason `default`. Hilt binds `AdaptiveUpdatePolicy` in `di/LocationShareModule.kt`.

`core/location/AdaptiveUpdatePolicy.kt` implements `next()` using the following ordered decision rules, with thresholds taken directly from the source code.

| Priority | Condition | Interval | Reason |
|---|---|---:|---|
| 1 | Battery level from 0% to 14% | 90 s | `LOW_BATTERY` |
| 2 | Speed is null, non-finite, or negative | 30 s | `DEFAULT` |
| 3 | Speed from 0 to 0.5 m/s | 90 s | `STATIONARY` |
| 4 | Speed above 0.5 and up to 1.5 m/s | 30 s | `DEFAULT` |
| 5 | Speed above 1.5 m/s, but accuracy is null or outside [0, 100] m | 30 s | `POOR_ACCURACY_FALLBACK` |
| 6 | Speed above 1.5 m/s, valid accuracy, and battery level from 15% to 100% | 15 s | `MOVING` |
| 7 | Remaining cases (e.g., missing or invalid battery level during fast movement) | 30 s | `DEFAULT` |

The 0–0.5 m/s range accommodates small speed fluctuations while stationary. Poor accuracy prevents the moving branch from increasing the update frequency. Low battery has the highest priority. `FusedLocationFixSource` reads `Location.speed` when `hasSpeed()` is true, and `AndroidBatteryLevelSource.percent()` uses `BatteryManager.BATTERY_PROPERTY_CAPACITY`, accepting only values from 0 to 100. F29 requires no Activity Recognition permission.

### 5.2. Integration with the Location Update Loop

```mermaid
flowchart TD
    A[Active session, check every 5 seconds] --> B{Location permission and session allow publishing?}
    B -->|No| C[Stop or skip this check]
    B -->|Yes| D[updateDecision: latest fix and current battery]
    D --> E{Update or retry due?}
    E -->|No| A
    E -->|Yes| F[publishUpdate / acquire fix or retry pending sample]
    F --> G{API confirms success?}
    G -->|Yes| H[Update lastSentAt and record SendLogEntry]
    G -->|Failure| I[Store error and pending sample as applicable]
    H --> A
    I --> A
```

- `LocationSharingController.currentSample()` updates `lastFixContext` from the newly obtained fix. `updateContext()` combines that fix information with the current battery level, and `updateDecision()` invokes the policy. The speed used to schedule the next update therefore comes from the latest fix obtained by the controller.
- `publishUpdateIfDue()` skips sessions that are inactive or have a pending stop, and handles lost permission before evaluating timing. When no publish error exists, the elapsed time since `lastSentAt` must reach the selected interval. `lastPublishAttempt` limits consecutive attempts using `minOf(interval, BASELINE_INTERVAL)` (a 30-second baseline). For example, a retry while stationary may occur after 30 seconds instead of 90.
- `ForegroundShareUpdates.kt` performs checks every five seconds while the lifecycle is `STARTED`, through `publishIfDue()`. `BackgroundSharing.publishUntilEnd()` also checks every five seconds while its foreground service is allowed to run. `app/app/build.gradle.kts` sets `BuildConfig.BACKGROUND_SHARING=true` in debug builds and `false` in release builds. Only the debug manifest declares `ShareForegroundService` and its related foreground service and notification permissions. `publishLock.tryLock()` prevents concurrent publishing, while expiry and stop operations are monitored independently. The interval is a target schedule. Actual sample receipt also depends on fix acquisition, connectivity, and Android scheduling.

### 5.3. Observability and Measurement

`core/location/UpdateSendLog.kt` provides `FileUpdateSendLog`, which records up to 2,000 rows in `noBackupFilesDir/f29/send-log.csv`, containing `shareId`, `seq`, `sentAt`, `intervalSeconds`, `reason`, `speedMps`, `batteryPct`, and `accuracyM`. The log contains no coordinates. `sendStats(entries, shareId)` filters entries by share ID, deduplicates them by `seq`, and calculates the baseline as follows.

```text
span = time of last send - time of first send (seconds)
sends = number of distinct recorded sequence numbers
baseline = floor(span / 30) + 1
```

`ui/context/ContextDataSourceImpl.kt` obtains actual device and sharing session information. `ContextViewModel` supplies state to `ContextScreen.kt`, which displays the interval, reason, successful update count, fixed 30-second baseline, permission and network information, location sample information, and outbox state. The screen also provides a JSON log for demonstrations.

`AdaptiveUpdateLoopTest.kt` contains `adaptiveLoopSendsFewerTimesThanTheFixedBaselineWhileStationary()`. It simulates 600 seconds with five-second ticks, a speed of 0.2 m/s, accuracy of 10 m, and battery level of 80%. The test expects seven sends and a baseline of 19, equivalent to approximately 63.2% fewer sends within the measurement window from the first to the last recorded send. These figures are the expected results of a simulation using a fake clock and repository. Actual device transmission counts and energy measurements remain to be collected. To complete the W5-T2 evidence, run controlled trials with comparable duration, battery level, motion, accuracy, and connectivity, retain the Context output and logs, and compare confirmed sends against the baseline.

## 6. Existing Test Cases and Testing Procedure

The following tables document tests present in the repository. Paths are relative to the indicated test source directories. Test execution results require confirmation through CI or a development environment with the necessary dependencies.

### 6.1. API Unit and Contract Tests (`api/src/modules/`)

| Test file | Main coverage |
|---|---|
| `location/domain/location-freshness.spec.ts`, `share-session.spec.ts` | Session states, two-minute freshness boundary, clock skew, accuracy, expiry, and revocation. |
| `location/application/start-share.use-case.spec.ts`, `publish-location.use-case.spec.ts`, `update-share.use-case.spec.ts`, `stop-share.use-case.spec.ts` | Session creation and modification, authorization, validation, deduplication, sample ordering, and stop operations. |
| `location/application/get-family-locations.use-case.spec.ts` | Audience and membership filtering, freshness, and null sample fields after a session ends. |
| `location/domain/place-proximity.spec.ts`, `saved-place.spec.ts`, `location/application/saved-places.service.spec.ts` | Distance, accuracy, authorization, and Saved Place/check-in validation. |
| `location/application/privacy.use-cases.spec.ts`, `location/infrastructure/location-retention.worker.spec.ts` | Privacy, stop-all, retention, and expiry. |
| `moments/domain/moment-rules.spec.ts`, `media-format.spec.ts`, `reaction.spec.ts` | Data limits, image formats, and reaction rules. |
| `moments/application/moments.use-cases.spec.ts`, `comments.use-cases.spec.ts`, `reactions.use-cases.spec.ts`, `media.use-cases.spec.ts` | Creation, editing, deletion, listing, comments, reactions, access control, and media handling. |
| `moments/presentation/moments-contract.spec.ts`, `media-contract.spec.ts`, `dto/moments-dto.spec.ts`, `dto/reaction-dto.spec.ts` | Swagger contracts and DTO validation. |
| `moments/infrastructure/sharp-image-sanitizer.spec.ts`, `orphan-media-cleanup.worker.spec.ts`, `prisma-moment-repositories.spec.ts` | Image sanitization, media cleanup, and persistence. |

### 6.2. API End-to-End Tests (`api/test/`)

| Test file | Representative scenarios |
|---|---|
| `location-sharing.e2e-spec.ts` | T14 FRESH with low accuracy, T15 expiry without a stop signal, T02/T03 selected-recipient sharing and revocation, 404 for revoked membership, deduplicating concurrent samples, and rejecting old sequence numbers. |
| `location.e2e-spec.ts` | PATCH removes recipients, switching to FAMILY, outsider/non-owner 404, stopped session 410, validation, and concurrent updates. |
| `location-share-replay.e2e-spec.ts` | Retrying session creation with the same command ID. |
| `location-saved-places.e2e-spec.ts` | MANUAL IN/OUT check-ins, verification, timeline, concurrent retries, private places, redaction, and Swagger. |
| `moments.e2e-spec.ts` | T08 photo upload, posting with a place, reading the feed and photos, commenting, outsider 404, non-author 403, duplicate requestId/clientCommentId, oversized or spoofed images, and EXIF/GPS metadata removal. |
| `moment-reactions.e2e-spec.ts` | Adding, changing, and removing reactions, concurrent writes, and 404 for outsiders and former members. |
| `sync-moments.e2e-spec.ts` | Snapshots, changes and tombstones following edits/deletions, comment counts, cursors, and 404 for outsiders and former members. |

### 6.3. Android Unit Tests

The root path is `app/app/src/test/java/com/familyconnect/app/`.

| Test file | Main coverage |
|---|---|
| `ui/home/familymap/MemberFreshnessTest.kt` | Two-minute boundary, a five-minute-old offline pin never being Live, a client clock unable to upgrade STALE, and age labels. |
| `ui/home/familymap/FamilyMapViewModelTest.kt`, `repository/familymaprepository/FamilyMapRepositoryImplTest.kt` | Map state, refresh removing revoked locations, failed loads clearing pins, selecting the latest usable sample, and clock skew adjustment. |
| `api/location/LocationShareRepositoryTest.kt`, `OwnShareStatusTest.kt` | Share API request and response mapping. |
| `ui/home/share/ShareLocationViewModelTest.kt`, `core/location/LocationSharingControllerTest.kt`, `ShareRecoveryTest.kt`, `LocalActiveShareStoreTest.kt` | Initialization, stopping, permission loss, retries, session recovery, and persistence. |
| `core/location/AdaptiveUpdatePolicyTest.kt` | Battery priority, 15% boundary, 0.5 m/s jitter, 100 m accuracy, missing or invalid inputs, and 90-second cap. |
| `core/location/AdaptiveUpdateLoopTest.kt`, `UpdateSendLogTest.kt` | Simulated update scheduling, 30-second stationary retry, send statistics, sequence deduplication, and log-write errors. |
| `core/location/BackgroundSharingTest.kt`, `ShareNotificationTest.kt` | Background update loop and sharing notifications. |
| `ui/home/places/PlacesViewModelTest.kt`, `CheckInViewModelTest.kt` | State, Saved Place operations, and check-ins. |
| `repository/momentsrepository/MomentsRepositoryImplTest.kt`, `api/moments/MomentHttpClientTest.kt` | Caching, pagination, DTO mapping, and HTTP contracts, including `cachedFeedIsShownOfflineAfterRestart()` and `freshCachedFeedSkipsTheServerButPullToRefreshAsks()`. |
| `ui/moments/capture/CaptureViewModelTest.kt`, `core/outbox/RoomMomentOutboxTest.kt` | Photos, drafts, posting, errors, and queued retries, including `anUnconfirmedPostIsRestoredWithItsPlaceAndTheSameRequest()` and `anOfflinePostIsQueuedAndSentOnceWithItsRequestIdWhenTheNetworkReturns()`. |
| `ui/moments/feed/FeedViewModelTest.kt`, `detail/MomentDetailViewModelTest.kt`, `edit/EditMomentViewModelTest.kt`, `albums/AlbumsViewModelTest.kt` (the latter paths are under `ui/moments/`) | Feed, interactions, editing, and album filters. |
| `ui/context/ContextViewModelTest.kt`, `ServerReadingTest.kt` | Context state and server readings. |

Instrumented tests under `app/app/src/androidTest/java/com/familyconnect/app/ui/` include `home/HomeTemplateTest.kt`, `home/PendingLocationNoticeTest.kt`, `moments/albums/AlbumsScreenTest.kt`, and `moments/ReactionBarScreenshotTest.kt`.

### 6.4. Test Commands

From `api/`, with Bun, dependencies, and the test environment configured, run the following commands.

```bash
bun run lint
bun run typecheck
bun run test
bun run test:e2e
```

From `app/`, with the JDK and Android SDK configured, run the following commands.

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:connectedDebugAndroidTest
```

### 6.5. Two-Device Demonstration Scenarios

1. Use test Profiles A and B in the same Family and C in another Family. A shares with B, who can see the location. Sensitive API requests from C must return 404. Change the audience to remove B, refresh the map or API, and verify that the sample is no longer visible.
2. Publish a synthetic sample with accuracy greater than 100 m and observe the Live state with the low-accuracy flag. Check freshness at the 120-second boundary while the session remains active, then stop or expire the session and verify that its marker disappears. Retry with a duplicate `clientSampleId` and an old `seq` to confirm that the latest sample is preserved.
3. Run a session while stationary and then while moving, observing changes to the reason and interval in Context. Test network loss, approximate location permission, and permission revocation. Record the elapsed time and send count according to Section 5.3.
4. Capture a test photo, toggle Add location, publish the Moment, and read the feed as B. Test comments and reactions, as well as editing and deletion by the poster. Attempt media access as C and unauthorized edits as B to verify access control.
5. Disconnect the network while posting, observe the queued state, and reconnect so that WorkManager processes the outbox. Verify that retries with the same `requestId` produce a single post. Create private and shared Saved Places and check in without a fix to verify visibility and `UNVERIFIED` results.

Under AGENTS.md, the reviewer must deliberately break the authorization rule for each outsider or revocation test and confirm that the test fails, as well as reviewing security-critical code directly. This walkthrough documents existing tests. Mutation testing has yet to be performed as part of this walkthrough.

## 7. Current Limitations and Areas for Improvement

| Limitation observed in the source code | Potential improvement or remaining work |
|---|---|
| F29 selects a target interval. GPS timeouts, network loss, OS scheduling, and polling can cause the sample receipt interval to exceed 120 seconds. | Collect experimental evidence for W5-T2 and the OS limits report, documenting the measurement conditions and latency. |
| `ShareForegroundService` and `BackgroundSharing` provide a proof of concept for background updates with notifications in debug builds. Release builds disable `BACKGROUND_SHARING`. Background execution depends on permissions and the OS. | Conduct real-device F24 testing, including force-stop, permission revocation, disabled notifications, and battery-saving modes. |
| Kotlin's `Freshness` enum has no `PERMISSION_UNAVAILABLE` state as described in F10. The location reading API provides four freshness states. | If extended, introduce a contract for reliably reported permission status while preserving compatibility with older clients. |
| The map repository reads REST directly and transitions the UI to Error when loading fails. The base map depends on OpenFreeMap resources. Offline region downloads are absent from this flow. | Improve offline usability through location caching with an appropriate TTL and purging when authorization is revoked. |
| The F12 Moment creation UI currently requires photos captured through TakePicture, with a maximum of 10 photos and a 500-character caption (`CaptureUiState.kt`). The API supports text-only posts and captions of up to 2,000 characters. | Complete Photo Picker and text-only creation in Android if the F12 scope is extended. |
| The F13 UI obtains a fix when Add location is enabled and allows renaming the place. `momentAt` comes from the first photo's capture time. Repository-level Moment editing currently updates the caption or clears the place. | Complete manual place selection, editable remembered times, and place editing. |
| Albums filter loaded Moments and use the same feed cursor. The Android feed does not yet call the moments changes endpoint. | Extend server-side filtering and integrate incremental synchronization if needed for larger histories. |
| Media upload and Moment creation are separate requests. Upload has no idempotency key, and orphan cleanup uses a 24-hour window. | Monitor orphaned images and long-lived draft recovery, and extend upload idempotency if required. |
| "Measure distance from me" sends the coordinates of both people to the public OSRM server (`RouteRepositoryImpl`), without names. | Run our own route server, or name the service in the privacy text. |
| Check-ins are manual actions using the distance and accuracy of submitted fixes. | Automatic geofencing under F23 is a proof of concept in the SRS and requires device-level evidence before becoming a core feature. |

The implementation illustrates how Location & Moments combines device context, server-side access control, and explicit UI states. F10 and F29 demonstrate the role of context awareness in communicating location reliability and adapting transmission frequency. Real-device measurements remain an essential part of the final project evidence.
