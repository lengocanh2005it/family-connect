# FamilyConnect Android app

Open this `app/` directory in Android Studio and sync the Gradle project.

## How to add a screen

Keep each screen and its ViewModel together under
[`app/src/main/java/com/familyconnect/app/ui/`](app/src/main/java/com/familyconnect/app/ui/).
Chat, family and moments use `ui/chat/`, `ui/family/` and `ui/moments/`.
The map screen lives in `ui/home/`. Auth screens live in `ui/auth/`, the auth
API client in `api/auth/`, and session management in `core/session/` under the app package.

Keep each `Name.kt` and `NameImpl.kt` pair in the same package. For example, `api/auth/`
contains both `AuthApi.kt` and `AuthApiImpl.kt`.

1. Create a feature package, for example `about/`, containing `AboutScreen.kt`
   and `AboutViewModel.kt`. Use `@HiltViewModel` and an `@Inject constructor`
   for the ViewModel; pass it and navigation callbacks into the screen.
2. Build the screen with `AppScreenLayout(title, onBack)`. Add scrollable
   content with `item` or `items`, and reuse `ui/common/components/` and
   `ui/common/theme/` for controls, colors and spacing.
3. Import the new screen and ViewModel in
   [ConnectNavHost.kt](app/src/main/java/com/familyconnect/app/ui/navigation/ConnectNavHost.kt)
   and add a destination inside its existing `NavHost`:

   ```kotlin
   composable("about") {
       val vm: AboutViewModel = hiltViewModel()
       AboutScreen(vm, onBack = ::back)
   }
   ```

4. Add an entry button to an existing screen, such as Settings. Pass an
   `onAbout: () -> Unit` callback from its destination using
   `onAbout = { nav.navigate("about") }`. Keep `startDestination = "map"`;
   no new Activity or manifest entry is needed.
5. Keep state and validation in the ViewModel. Expose changing state through
   `StateFlow` and collect it with `collectAsStateWithLifecycle()` in the screen.
   Use `SavedStateHandle` for small restorable inputs. Never ship placeholder
   text or mock data; put every visible text in `strings.xml`, in English and Vietnamese.

See [the complete About screen example](docs/how-to-add-a-screen.md) for code,
imports, the Settings entry point and state ownership guidance. Follow the
[UI guidelines](docs/ui-guidelines.md) when composing the screen.

For screens that load data, follow the
[Loading / Content / Empty / Error contract](docs/how-to-add-a-screen.md#loading-content-empty-and-error):
use a full-screen `AppLoadingOverlay` overlay, main content, a context-specific Empty view,
and an error toast with Retry that preserves existing data/input. Hide loading
after failure, including initial-load failure; show it again when Retry starts.
See the [reference screen](docs/how-to-add-a-screen.md#reference-screen) for a
working example of all four outcomes with a sealed StateFlow state and Retry.

## Verify the screen

From this directory:

```sh
./gradlew :app:assembleDebug :app:lintDebug testDebugUnitTest
```

Place ViewModel unit tests in `app/src/test/java/`.

To run one class, for example:

```sh
./gradlew testDebugUnitTest --tests 'com.familyconnect.app.ui.messages.MessagesViewModelTest'
```

Check the entry point, toolbar Back, system Back, input validation, rotation,
keyboard, scrolling, large text and TalkBack. With an emulator or device connected:

```sh
./gradlew :app:connectedDebugAndroidTest
```

Existing instrumented tests live in `app/src/androidTest/java/`. They cover the Room
migration and outbox storage, and the main screens, for example `HomeTemplateTest`
(message sheet, returning from the camera screen) and `FeatureViewModelTest`
(photo orientation, form restoration without the password). They do not launch or
operate the external camera application. CI does not run them.

## Location permission onboarding

**Get location** explains foreground location access before the Android prompt.
Both Precise and Approximate are accepted. Pressing the active location button
turns it off, cancels pending work and removes the device marker and accuracy;
press **Get location** again for a new fix. While Home is on screen and location is on, the device
marker moves with a new fix about every 5 s; the camera does not follow it. This does not revoke OS permission. Denying access leaves Chat and
Moments available; permanent denial offers **Open Settings** only on tap.
Returning from Settings refreshes the permission without reopening Settings or
requesting access again. Revocation clears the device location marker and
cancels pending location work. No background location permission is requested.

## Replay experiment (F29)

An offline, deterministic replay of a synthetic journey through the fixed and
adaptive update policies. It measures tracking quality only; it says nothing
about battery. It needs no phone, network service or production data. The
contract is in `docs/srs/04-specs-location.md` (F29 extension).

```
cd app
REPLAY_FIXTURE=<file> REPLAY_CONFIG=<file> ./gradlew :app:testDebugUnitTest --tests '*ReplayEntry'
```

PowerShell: `$env:REPLAY_FIXTURE=<file>; $env:REPLAY_CONFIG=<file>; ./gradlew ...`.
Relative paths are resolved from the module directory `app/app` (for example
`src/test/resources/replay/fixtures/outage-delay.json`); absolute paths also work.
With no variables it runs every fixture in `app/app/src/test/resources/replay/fixtures/`
with `config/default.json`. Reports are written to
`app/app/build/replay/<fixture id>.report.json`.

Fixtures: `stationary-offset` (hand-checked known error), `stationary-jitter`,
`steady-travel`, `stop-start`, `turn`, `missing-fixes` (fix failures) and
`outage-delay` (outage, delayed delivery and loss).

## Map: MapLibre + OpenFreeMap (no API key)

Home uses MapLibre Native OpenGL with OpenFreeMap vector tiles, based on
OpenStreetMap/OpenMapTiles. No API key, registration or billing account is
required for the public map service. GPS still uses Play services Location
independently of the map renderer and does not require a Google Maps key.

The local style is `app/src/main/res/raw/osm_style.json`: cream land, green parks,
blue water and white to light grey roads, so that the yellow route line stands out. It includes local
street/place names and prefers `name:vi` where present. Noto Sans glyphs are
served by OpenFreeMap. Source tiles run through z14 and are overzoomed for
closer views.

### 2D / 3D buildings

The **2D/3D** button on the map toggles building extrusion and camera tilt
(30 degrees in 3D, zero in 2D). 3D is the default. It retains the current map center, zoom and bearing.
The selected mode and camera survive navigation/rotation within the current
Home ViewModel; they are not persisted after process death.

Buildings appear from zoom 14 and grow to their source height by zoom 15.
Heights/base use `render_height` and `render_min_height`; `hide_3d` features are
excluded. Heights can be estimates in upstream map data, not surveyed values.
No arbitrary height is assigned when height data is missing. This is extruded
building geometry, not photorealistic meshes or 3D terrain. The standard location
marker and blue accuracy area remain unchanged.

The initial camera shows a fixed point in Ho Chi Minh City at street scale (zoom 16),
without implying it is the user's current location. Press **Get location** for a foreground fix and to center on the device.

The app uses an identifiable HTTP User-Agent and caches map responses respecting
server headers. It keeps one map behind the Messages sheet. Attribution is
visible at the bottom; preserve both OpenMapTiles and OpenStreetMap credit when
editing styles. Public map hosting is best effort and does not provide an SLA.

### Route to a member

**Measure distance from me** on a member's card asks the public OSRM server
(`https://router.project-osrm.org/`, `di/RoutingModule.kt`) for a driving route. The
request holds the coordinates of both people and nothing else about them. It is
repeated when either person has moved more than 50 m. Without an answer the app
draws a straight line. See L13 in `docs/report/limits-and-future-work.md`.

### Links

- Provider: https://openfreemap.org/
- Integration: https://openfreemap.org/quick_start/
- Attribution: https://openfreemap.org/#attribution
- Building rendering: https://maplibre.org/maplibre-native/android/examples/styling/building-layer/
- SDK release: https://github.com/maplibre/maplibre-native/releases/tag/android-v13.5.4

OpenGL is used for compatibility across the team's devices. Offline downloads
are not implemented; consult the provider's current terms before adding them.
