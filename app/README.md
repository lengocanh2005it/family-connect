# FamilyConnect Android app

Open this `app/` directory in Android Studio and sync the Gradle project.

## How to add a screen

Follow **Screen → ViewModel** and keep each feature under
`app/src/main/java/com/familyconnect/app/`.

1. Create a feature package, for example `about/`, containing `AboutScreen.kt`
   and `AboutViewModel.kt`. Use `@HiltViewModel` and an `@Inject constructor`
   for the ViewModel; pass it and navigation callbacks into the screen.
2. Build the screen with `AppScreenLayout(title, onBack)`. Add scrollable
   content with `item` or `items`, and reuse `common/components/` and
   `common/theme/` for controls, colors and spacing.
3. Import the new screen and ViewModel in
   [ConnectNavHost.kt](app/src/main/java/com/familyconnect/app/navigation/ConnectNavHost.kt)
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
   Use `SavedStateHandle` for small restorable inputs. Mock data belongs directly
   in the ViewModel and uses Lorem ipsum content; each screen has independent
   data. Keep submit actions disabled until their implementation is available.

See [the complete About screen example](docs/how-to-add-a-screen.md) for code,
imports, the Settings entry point and state ownership guidance. Follow the
[UI guidelines](docs/ui-guidelines.md) when composing the screen.

For screens that load data, follow the
[Loading / Content / Empty / Error contract](docs/how-to-add-a-screen.md#loading-content-empty-and-error):
use a full-screen `AppLoadingOverlay` overlay, main content, a context-specific Empty view,
and an error toast with Retry that preserves existing data/input. Hide loading
after failure, including initial-load failure; show it again when Retry starts.
Try the [runnable state template](docs/how-to-add-a-screen.md#runnable-state-template)
from **Cài đặt → Màn mẫu trạng thái** in a debug build. It demonstrates all four
outcomes with a sealed StateFlow state, a repository interface/fake and Retry,
without changing existing feature flows.

## Verify the screen

From this directory:

```sh
./gradlew :app:assembleDebug :app:lintDebug testDebugUnitTest
```

Place ViewModel unit tests in `app/src/test/java/`.

To run one class, for example:

```sh
./gradlew testDebugUnitTest --tests 'com.familyconnect.app.messages.MessagesViewModelTest'
```

Check the entry point, toolbar Back, system Back, input validation, rotation,
keyboard, scrolling, large text and TalkBack. With an emulator or device connected:

```sh
./gradlew :app:connectedDebugAndroidTest
```

Existing instrumented tests live in `app/src/androidTest/java/`:

- `HomeTemplateTest`: message sheet dismissal/reopening, the disabled create-group
  form and returning from the camera screen to the feed.
- `TemplateScreenTest`: the isolated state template, Retry and returning to Settings/map.
- `FeatureViewModelTest`: form restoration and clearing the captured photo on Back.

These tests do not launch or operate the external camera application.

## Location permission onboarding

**Get location** explains foreground location access before the Android prompt.
Both Precise and Approximate are accepted. Pressing the active location button
turns it off, cancels pending work and removes the device marker and accuracy;
press **Get location** again for a new fix. This does not revoke OS permission. Denying access leaves Chat and
Moments available; permanent denial offers **Open Settings** only on tap.
Returning from Settings refreshes the permission without reopening Settings or
requesting access again. Revocation clears the device location marker and
cancels pending location work. No background location permission is requested.

After building the debug and test APKs, run the system permission cases on an
API 31+ device or emulator:

```sh
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
bash scripts/test-location-permissions.sh DEVICE_SERIAL
```

The runner installs both APKs and resets **only this app's location permissions**
before each case; it also clears the onboarding preference and signs out the
in-memory test session. Use a development install. It checks disclosure dismissal
and recreation, normal denial with Chat/Feed navigation, permanent denial with a
single Settings round trip, both accuracy choices using the system dialog, and
permission grants detected on resume from Settings. Reports are saved under
`app/build/reports/location-permissions/`. To rerun against APKs already installed,
set `SKIP_INSTALL=1`. Chat/Feed use the current template
data; these checks cover navigation availability rather than backend delivery.

## Map: MapLibre + OpenFreeMap (no API key)

Home uses MapLibre Native OpenGL with OpenFreeMap vector tiles, based on
OpenStreetMap/OpenMapTiles. No API key, registration or billing account is
required for the public map service. GPS still uses Play services Location
independently of the map renderer and does not require a Google Maps key.

The local pastel style is `app/src/main/res/raw/osm_style.json`: cream land,
mint parks, pale blue water, soft roads and soft blue-gray buildings (`#B8C5D1`). It includes local
street/place names and prefers `name:vi` where present. Noto Sans glyphs are
served by OpenFreeMap. Source tiles run through z14 and are overzoomed for
closer views.

### 2D / 3D buildings

The **3D** chip beside **Lấy vị trí** toggles building extrusion and camera tilt
(50 degrees in 3D, zero in 2D). It retains the current map center, zoom and bearing.
The selected mode and camera survive navigation/rotation within the current
Home ViewModel; they are not persisted after process death.

Buildings appear from zoom 14 and grow to their source height by zoom 15.
Heights/base use `render_height` and `render_min_height`; `hide_3d` features are
excluded. Heights can be estimates in upstream map data, not surveyed values.
No arbitrary height is assigned when height data is missing. This is extruded
building geometry, not photorealistic meshes or 3D terrain. The standard location
marker and blue accuracy area remain unchanged.

The initial camera shows central Ho Chi Minh City at street scale to make the
building mode visible, without implying it is the user's current location.
Press **Lấy vị trí** for a foreground fix and to center on the device.

The app uses an identifiable HTTP User-Agent and caches map responses respecting
server headers. It keeps one map behind the Messages sheet. Attribution is
visible at the bottom; preserve both OpenMapTiles and OpenStreetMap credit when
editing styles. Public map hosting is best effort and does not provide an SLA.

- Provider: https://openfreemap.org/
- Integration: https://openfreemap.org/quick_start/
- Attribution: https://openfreemap.org/#attribution
- Building rendering: https://maplibre.org/maplibre-native/android/examples/styling/building-layer/
- SDK release: https://github.com/maplibre/maplibre-native/releases/tag/android-v13.5.4

OpenGL is used for compatibility across the team's devices. Offline downloads
are not implemented; consult the provider's current terms before adding them.
