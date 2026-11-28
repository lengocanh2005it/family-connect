# Toast Usage Guide

The shared top toast components are `AppToastContainer`, `AppToastHost` and
`AppToastState`. They support **6 types**, optional titles and actions, automatic
dismissal, and horizontal swipe dismissal.

**Loading toasts are an exception, not the default loading UI.** First consider
an inline indicator, `AppButton(isLoading = true)`, or `AppLoadingOverlay` (the
shared AppLoading component). See the decision guide in section 7.

## 1. Getting Started

`MainActivity` already mounts `AppToastContainer` inside `FamilyConnectTheme`,
above `AppNavHost`. Screens access `LocalAppToastState.current`; do not add another
host to each screen.

```kotlin
import androidx.compose.runtime.Composable
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.model.AppToastType
import com.familyconnect.app.ui.common.components.LocalAppToastState

@Composable
fun ToastExample() {
    val toast = LocalAppToastState.current
    AppButton(
        text = "Show success",
        onClick = {
            toast.show("Lorem ipsum dolor sit amet.", type = AppToastType.Success)
        },
    )
}
```

Defaults: `type = Info`, no title, no action, and `duration = Short` (4 seconds).
`Loading` defaults to `Indefinite`. `message` must not be blank; a blank optional
title is omitted. Call `show()` and `dismiss()` on the main thread, from callbacks
or effects, never directly during composition. Show real success feedback only
after the feature confirms the operation succeeded.

For another entry point, wrap its navigation/content in `AppToastContainer`
inside `FamilyConnectTheme`. A custom host can use `rememberAppToastState()` and
`AppToastHost(state)` when a feature needs to own the placement explicitly.

## 2. Filled Appearance and Types

### Types

| Type | Preview | Container / content | Use for |
|---|---|---|---|
| `Neutral` | ![Neutral toast with info icon](./previews/toast-neutral.png) | `surfaceContainerHigh` / `onSurface` | Low-priority acknowledgments such as copying a value |
| `Success` | ![Success toast with check icon](./previews/toast-success.png) | `#E2F2E7` / `#287344` | A completed operation |
| `Error` | ![Error toast with circle X icon](./previews/toast-error.png) | `errorContainer` / `error` | A failed operation with a short recovery message |
| `Warning` | ![Warning toast with alert triangle](./previews/toast-warning.png) | `#FFF0CC` / `#8A5B12` | A condition needing attention before continuing |
| `Info` | ![Info toast with info icon](./previews/toast-info.png) | `#E4EEFA` / `#2C63A0` | Useful, noncritical updates |
| `Loading` | ![Loading toast with spinner](./previews/toast-loading.png) | `surfaceContainerHigh` / `onSurface` | Exceptional nonblocking progress; see section 7 |

```kotlin
// These calls belong in separate event callbacks; the newest toast replaces the old one.
toast.show("Lorem ipsum dolor sit amet.", AppToastType.Neutral)
toast.show("Lorem ipsum dolor sit amet.", AppToastType.Success)
toast.show("Lorem ipsum dolor sit amet.", AppToastType.Error)
toast.show("Lorem ipsum dolor sit amet.", AppToastType.Warning)
toast.show("Lorem ipsum dolor sit amet.", AppToastType.Info)
```

All types have a filled surface with **no border, shadow or gradient**. They use
shared 12 dp corners, SF Pro typography and Lucide icons. Semantic colors live in
`ui/common/theme/ (`AppSpacing.kt`, `AppShapes.kt`, `AppToastColors.kt`)`; error and neutral colors come from `MaterialTheme`.
Do not hardcode alternative colors in feature screens.

Use field validation for an input error, an inline state for a persistent issue,
and a dialog when the user must make a decision. A toast is temporary feedback;
critical information must remain available in the screen after it disappears.

## 3. Message, Title and Action

![Error toast with title, message and plain Retry action](./previews/toast-action.png)

```kotlin
import androidx.compose.runtime.Composable
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.model.AppToastAction
import com.familyconnect.app.ui.common.model.AppToastDuration
import com.familyconnect.app.ui.common.model.AppToastType
import com.familyconnect.app.ui.common.components.LocalAppToastState

@Composable
fun RetryToastExample(onRetry: () -> Unit) {
    val toast = LocalAppToastState.current
    AppButton(
        text = "Show retry example",
        onClick = {
            toast.show(
                message = "Lorem ipsum dolor sit amet.",
                type = AppToastType.Error,
                title = "Lorem ipsum",
                duration = AppToastDuration.Long,
                action = AppToastAction("Retry", onClick = onRetry),
            )
        },
    )
}
```

The optional title sits above the message. The optional action sits below it. It uses `AppButtonStyle.TextOnly`, a
button style dedicated to plain text actions: no extra padding or minimum
layout height, no ripple, splash or press animation. Compose's default
expanded touch handling does not enlarge its visible layout. The label must
not be blank.

Tapping an action dismisses its toast before running the callback. The feature
owns retry behavior, request validation and prevention of duplicate operations.
An outgoing toast cannot dismiss a newer one, but its action callback can still
run during the exit transition; keep callbacks safe to repeat when needed.

## 4. Padding, Width and Large Text

![Two-line toast message](./previews/toast-overflow.png)

This crop demonstrates a message that fits on two lines. It does not show
truncation or an enlarged-font test; overflow uses ellipsis as described below.

| Property | Value |
|---|---|
| Content horizontal / vertical padding | 16 / 12 dp |
| Icon-to-content gap | 12 dp |
| Title/message/action gap | 4 dp |
| Status icon / spinner | 22 dp; spinner stroke 2 dp |
| Corners | `AppShapes.small`, 12 dp |
| Maximum width | 560 dp |
| Host outer padding | 16 dp, after top and horizontal safe-drawing insets |
| Message typography | SF Pro `bodyMedium` |
| Title / action typography | SF Pro `titleSmall` / `labelLarge`, semibold |

The host overlays content without moving the screen layout. Width fills the
available parent up to 560 dp, and the host is centered at the top on tablets.
Its insets avoid the status bar and display cutouts. The screen behind remains
interactive outside the toast.

The **message is limited to two lines**, with ellipsis on overflow. Keep it short;
put detailed instructions or persistent errors in the screen. Title and action
labels can wrap, and toast height grows with font scale; do not force a fixed
height. Colors, icons and text all identify the state.

## 5. Duration and Replacement

| Duration | Base time | Use for |
|---|---|---|
| `Short` | 4 seconds | Regular acknowledgments; default except loading |
| `Long` | 8 seconds | More text or a supporting action |
| `Indefinite` | Until dismissed/replaced | Exceptional ongoing feedback; default for loading |

Android accessibility settings can extend finite timeouts. `Loading` can accept
an explicit duration, but hiding its indicator does not complete or cancel work.

```kotlin
toast.show("Lorem ipsum dolor sit amet.", duration = AppToastDuration.Long)
toast.dismiss()
```

There is **one visible toast and no queue**. A new message replaces the current
one, including a loading toast. Repeating the same text creates a new toast and
restarts its timer. Old timers, swipe dismissal and action dismissal cannot
clear a newer toast.

`dismiss()` closes the current toast. `dismiss(capturedToast)` only closes that
specific instance; use the latter when asynchronous cleanup belongs to an older
operation. State lasts for the container's composition lifetime and does not
restore stale notifications after activity recreation. Business state must
remain in the feature, not in the toast.

## 6. Dismissal and Accessibility

There is **no X button**. Drag left or right at least **32 dp beyond touch slop**
and release to dismiss. Short or cancelled drags spring back. Vertical drags do
not move or dismiss the toast. Loading toasts support the same dismissal.
The host still uses a vertical slide/fade transition when a toast enters/exits;
this animation does not enable vertical swipe dismissal.

A semantic dismiss action supplies an alternative for accessibility services.
Errors use an assertive live region; other types use a polite live region.
Status icons have descriptions and the spinner exposes progress semantics.
Actions expose button semantics and use their visible labels as accessible names.
Pass localized messages, titles and labels in production.

Static documentation does not verify gestures or announcements. Check horizontal swipes,
short/cancelled drags, action taps, rapid replacement, TalkBack, accessibility
timeout settings and cutout insets on a device before visual sign-off.

## 7. Loading — Use Sparingly and Compare with AppLoading

**Do not use a loading toast for every request.** Prefer the loading indicator
closest to the task. Before choosing `AppToastType.Loading`, consider whether
`AppLoadingOverlay` or the existing inline/button loading is more appropriate.

| Situation | Recommended component | Reason |
|---|---|---|
| A single button submits work | `AppButton(isLoading = true)` | Shows progress at the trigger and prevents repeat taps |
| A list/section loads while other content remains usable | Inline progress or section loading state | Keeps progress attached to the affected content |
| The screen must block input while an operation runs | `AppLoadingOverlay(isLoading = true)` | Modal overlay blocks interaction; Back/outside taps do not dismiss it |
| Background work genuinely needs temporary global visibility while the screen stays usable | `AppToastType.Loading`, only after considering the options above | Nonmodal and swipe-dismissible; cannot enforce blocking or retain critical status |

The project's AppLoading implementation is named **`AppLoadingOverlay`**. It uses
the bundled Lottie animation over a dimmed backdrop in an Android `Dialog`.
Drive `isLoading` from the feature state and reset it for success, failure and
cancellation. Do not show a loading toast and an overlay for the same operation.

```kotlin
import androidx.compose.runtime.Composable
import com.familyconnect.app.ui.common.components.AppLoadingOverlay

@Composable
fun BlockingProgress(isSaving: Boolean) {
    AppLoadingOverlay(isLoading = isSaving)
}
```

For an exceptional nonblocking toast, call the following at the corresponding
operation events, not sequentially during composition:

```kotlin
// Start: only if a loading toast is justified for this background task.
toast.show("Lorem ipsum dolor sit amet.", type = AppToastType.Loading)
val loadingToast = toast.currentToast

// Success: when the operation actually completes.
toast.show("Lorem ipsum dolor sit amet.", type = AppToastType.Success)

// Failure: in the failure path instead of success.
toast.show("Lorem ipsum dolor sit amet.", type = AppToastType.Error)

// Cancellation/cleanup: dismiss only the indicator owned by this operation.
toast.dismiss(loadingToast)
```

A loading toast has no automatic timeout by default. Always provide a completion,
failure and cancellation path; dismiss owned feedback when the screen/task ends.
Swiping it away **only hides feedback; it does not cancel the operation**. Another
toast may replace it while the task is still running. Do not rely on it as the
only progress/status source for a long-running or important task.

Dialogs render above the root toast host. If a blocking overlay is active, end
its loading state before showing the result toast. A feature dialog that needs
its own feedback can mount a local `AppToastContainer` inside that dialog.

## 8. API and Supported Behavior

| API / parameter | Default | Behavior |
|---|---|---|
| `AppToastContainer(modifier, state, content)` | Remembered state | Provides `LocalAppToastState` and overlays one host above content |
| `rememberAppToastState()` | Empty | State remembered for composition lifetime |
| `AppToastHost(state, modifier)` | Caller supplies state | Displays, times and transitions the current toast |
| `LocalAppToastState.current` | Requires a container | Access to the nearest shared state |
| `show(message, type, title, duration, action)` | See below | Replaces the current toast; main-thread call |
| `message` | Required | Nonblank text, up to two displayed lines |
| `type` | `Info` | One of six `AppToastType` values |
| `title` | `null` | Optional; blank title becomes null |
| `duration` | `Short`; `Indefinite` for loading | Timeout starts while the host displays this instance |
| `action` | `null` | `AppToastAction(label, onClick)`; label must not be blank |
| `currentToast` | `null` | Read-only current instance, useful for scoped cleanup |
| `dismiss(toast)` | Current toast | Dismisses only if the supplied instance is still current |

## 9. Preview and verification

The component crops above illustrate appearance only. The current Home screen
is a map template; it does not contain an API health check or a toast showcase.
Verify swipes, replacement,
action behavior and enlarged text in a feature integration on a device.
See [UI Guidelines](ui-guidelines.md) for the shared preview conventions.
