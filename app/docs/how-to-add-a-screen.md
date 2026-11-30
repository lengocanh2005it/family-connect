# How to add a screen

Follow the existing MVVM pattern: **Screen → ViewModel**.
The app is a flow template; design each feature's UI for its actual requirements.

This example adds **About** under Settings. Paths below are relative to
`app/app/src/main/java/com/familyconnect/app/ui/`. The example files are not yet in the app.

## 1. Create the screen and ViewModel

```text
about/
├── AboutScreen.kt
├── AboutViewModel.kt
└── components/          # Only if the screen needs its own components
```

`about/AboutViewModel.kt`:

```kotlin
package com.familyconnect.app.ui.about

import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
internal class AboutViewModel @Inject constructor() : ViewModel() {
    val title = "About"
    val description = "Connect your family through chat and shared moments."
}
```

`about/AboutScreen.kt`:

```kotlin
package com.familyconnect.app.ui.about

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.familyconnect.app.ui.common.components.AppScreenLayout

@Composable
internal fun AboutScreen(vm: AboutViewModel, onBack: () -> Unit) {
    AppScreenLayout(vm.title, onBack) {
        item { Text(vm.description) }
    }
}
```

`AppScreenLayout` provides the header, Back button, scrollable content, spacing
and system/keyboard insets. Add content with `item` or `items`.

## 2. Register the route

In [ConnectNavHost.kt](../app/src/main/java/com/familyconnect/app/ui/navigation/ConnectNavHost.kt),
import the new types:

```kotlin
import com.familyconnect.app.ui.about.AboutScreen
import com.familyconnect.app.ui.about.AboutViewModel
```

Add this destination inside the existing `NavHost`:

```kotlin
composable("about") {
    val vm: AboutViewModel = hiltViewModel()
    AboutScreen(vm, onBack = ::back)
}
```

The host already imports `androidx.hilt.navigation.compose.hiltViewModel`.
Hilt creates the destination's VM and injects its dependencies. Keep
`startDestination = "map"`; no new Activity or manifest entry is needed.

## 3. Add an entry point

In `settings/SettingsScreen.kt`, add `onAbout: () -> Unit` to the existing
`SettingsScreen` parameters, keeping `vm: SettingsViewModel`, `onBack` and the
optional `onTemplate` callback used by the debug state sample.
Import `com.familyconnect.app.ui.common.components.AppButton` and add this item
to its `AppScreenLayout` content:

```kotlin
item { AppButton(text = "About", onClick = onAbout) }
```

Update the existing Settings destination in `ConnectNavHost.kt`:

```kotlin
composable("settings") {
    val vm: SettingsViewModel = hiltViewModel()
    SettingsScreen(
        vm,
        onBack = ::back,
        onTemplate = { nav.navigate("state-template") },
        onAbout = { nav.navigate("about") },
    )
}
```

Expected flow: `map → settings → about → Back → settings → Back → map`.

## 4. When adding state or actions

- **Screen:** render state, handle UI interactions and invoke VM functions or
  navigation callbacks. Keep focus, animations and sheet visibility here.
- **ViewModel:** own screen state, validation and data operations. Inject
  `SavedStateHandle` through `@Inject constructor` when needed;
  Hilt already provides it. Keep small restorable inputs in `SavedStateHandle`,
  passwords and bitmaps in memory only.
- Collect `StateFlow` with `collectAsStateWithLifecycle()` so input-dependent UI
  updates immediately. Reading only `flow.value` does not subscribe Compose.
- Mock data lives directly in each ViewModel and uses Lorem ipsum content.
  It is independent between screens; demo mutations have been removed. Keep submit
  actions disabled until implemented. For API work, reuse `NetworkModule`, use
  `viewModelScope`, and expose loading/error/retry.
  Report success after server confirmation and preserve coroutine cancellation.
- Keep screen state with its ViewModel. Put shared UI models in
  `com.familyconnect.app.ui.common.model` and domain models in `com.familyconnect.app.model`.
- Put screen-only components in the screen's `components/` folder. Shared
  components use the `App` prefix and live in `com.familyconnect.app.ui.common.components`.
  Pass data and callbacks to child components.

Reuse [UI Guidelines](ui-guidelines.md) and the shared
[buttons](button-usage.md), [fields](text-field-usage.md),
[dialogs](dialog-usage.md) and [toasts](toast-usage.md).
The theme and toast host are already installed at the app root.

### Loading, Content, Empty and Error

Use the following contract for screens that load data. The About example above
only demonstrates static content; a data-loading template must demonstrate and
test all four outcomes.

| State | Required behavior |
|---|---|
| Loading | Show an `AppLoadingOverlay` overlay covering the entire screen while the request is running. |
| Content | Show the main screen content after a successful request with data. |
| Empty | Show a screen-specific empty view after a successful request with no data. Design it for the feature's context; the template provides one simple example. |
| Error | Hide the loading overlay, preserve the existing data and user input, and show an error toast with a **Retry** action. On an initial-load failure, preserve the initial screen background. |

Retry starts a new request and shows the loading overlay again. Keep the loading
flag active only while a request is running; waiting for the user to tap Retry
does not count as loading. A failed request must not replace existing content
with Empty, clear the form, or report success.

### Runnable state template

In a debug build, open **map → Settings → State demo**. This adds a
separate destination; existing map, messages, chat, feed, capture and QR routes
keep their behavior. The entry and destination are absent from release builds.

The sample screen and ViewModel live in
[`template/`](../app/src/main/java/com/familyconnect/app/ui/template/):

- `TemplateViewModel` exposes a `StateFlow<TemplateUiState>` with sealed Initial,
  Loading, Content, Empty and Error states. Loading and Error retain the last
  stable content. Concurrent load taps are ignored and cancellation is rethrown.
- [TemplateRepository](../app/src/main/java/com/familyconnect/app/template/TemplateRepository.kt)
  defines the loading contract. `TemplateModule` binds it to
  `FakeTemplateRepository` in the ViewModel component, so the example has no
  shared app store and makes no network requests.
- `TemplateScreen` renders the state, uses `AppLoadingOverlay`, and owns a local
  toast host. Error shows an indefinite Retry toast; leaving the destination
  removes that toast without affecting another screen.

Try these paths:

1. Open the sample and tap **Load transient error** first: loading ends, the initial
   background stays visible, and the toast offers **Retry**. Retry requests the
   same scenario and recovers to Lorem ipsum content.
2. With content visible, tap **Load transient error** again: the content remains
   behind the error toast. Retry shows loading over that content and recovers.
3. Tap **Load empty** to show the example's own empty view, then **Load content**
   to restore content. Toolbar Back returns to Settings, then to the map.

The fake delays each request by 600 ms. Its transient-error scenario alternates
failure and recovery so Retry is repeatable. These scenario buttons are demo
controls, not a pattern to copy into a product screen. The sample has no editable
form; existing form ViewModels continue to own their inputs.

See
[`TemplateViewModelTest`](../app/src/test/java/com/familyconnect/app/ui/template/TemplateViewModelTest.kt)
for state transitions, retained content, retries, duplicate requests and
cancellation, and
[`TemplateScreenTest`](../app/src/androidTest/java/com/familyconnect/app/ui/template/TemplateScreenTest.kt)
for the rendered outcomes, Retry action and return to Settings/map.

## 5. Verify

- Open the screen from its entry point; check toolbar Back and system Back.
- Check validation, loading/error/retry, state after rotation and resource cleanup.
- Check keyboard, scrolling, enlarged text, TalkBack and system-bar insets.

For a data-loading template, verify each outcome in the implementation and tests:

- [ ] A pending request shows the full-screen loading overlay.
- [ ] Success with data hides loading and shows Content.
- [ ] Success without data hides loading and shows the feature's Empty view.
- [ ] Failure hides loading, preserves data/input and shows a Retry toast.
- [ ] Initial-load failure preserves the initial background and offers Retry.
- [ ] Tapping Retry starts another request and shows loading again; success or
  failure then follows the same contract.

From `app/`, with the Android SDK and a compatible JDK:

```sh
./gradlew :app:assembleDebug :app:lintDebug
```

Put local ViewModel tests in `app/src/test/java/`, using JUnit 4, MockK,
Turbine and coroutines-test. See
[CreateGroupViewModelTest](../app/src/test/java/com/familyconnect/app/ui/family/creategroup/CreateGroupViewModelTest.kt)
for input limits, StateFlow emissions and form restoration. Run without a device:

```sh
./gradlew testDebugUnitTest
```

With an emulator or device connected:

```sh
./gradlew :app:connectedDebugAndroidTest
```

For test examples, see
[HomeTemplateTest](../app/src/androidTest/java/com/familyconnect/app/ui/home/HomeTemplateTest.kt)
for navigation and
[FeatureViewModelTest](../app/src/androidTest/java/com/familyconnect/app/ui/mvvm/FeatureViewModelTest.kt)
for state ownership and restoration.
