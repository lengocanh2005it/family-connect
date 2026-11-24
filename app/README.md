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
