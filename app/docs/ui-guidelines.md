# UI Guidelines

This document defines the shared UI theme for every FamilyConnect Android screen.

## Theme

FamilyConnect uses **light mode only**, including when Android is set to dark mode. There is no dark palette or theme switch in Settings. System dark mode and wallpaper-based dynamic colors must not override the app palette.

| Role | Color | Material 3 tokens |
|---|---|---|
| App background and default surface | `#F7F7F5` | `background`, `surface` |
| Default text and surface content | `#262626` | `onBackground`, `onSurface` |
| Supporting text and icons | `#666660` | `onSurfaceVariant` |

- Use the shared `FamilyConnectTheme` in `app/app/src/main/java/com/familyconnect/app/ui/theme/Theme.kt`. Screens use `MaterialTheme.colorScheme` instead of repeating hex values.
- The root `Surface` paints the app background and provides the default content color. Components with their own semantic colors, such as buttons and errors, retain their Material 3 color roles.
- The Android window background matches the app background, and automatic force-dark is disabled in `app/app/src/main/res/values/themes.xml`.
- `MainActivity.kt` enables edge-to-edge drawing with dark system-bar icons for the
  light palette, independently of system dark mode. Screens apply system-bar insets;
  the toast host applies safe-drawing insets. Check icon contrast on a device.

## Typography

Use **SF Pro** throughout the app. The Regular (400), Medium (500), and Bold (700) fonts are bundled locally. SemiBold (600) uses the Bold font, so no network connection is needed.

- `FamilyConnectTheme` applies SF Pro to all 15 Material 3 typography styles while preserving their default sizes, weights, line heights, and letter spacing. Use `MaterialTheme.typography` for screen text.
- The Android window theme uses the same family for native text controls.
- SF Pro font files are bundled locally in `app/app/src/main/res/font/`.

## Acceptance checks

Verify the theme manually on an Android device or emulator:

| Scenario | Expected result |
|---|---|
| Open a screen with headings, body text, and buttons while offline | All text uses SF Pro with the appropriate weight |
| Display Vietnamese text such as “Kết nối gia đình — Đặng, Nguyễn, Trường” | Accented letters render correctly without missing glyphs or clipped marks |
| Launch with Android in light mode | App background/default surfaces use `#F7F7F5`; default text uses `#262626` |
| Launch with Android in dark mode | The same light palette is used, including the window background during launch |
| Change system light/dark mode while the app is open | The app retains its light palette; status/navigation bar icons remain readable |
| Change the system wallpaper/color palette | The app retains its configured colors |
| Open Settings when implemented | No dark-mode or follow-system theme option is offered |

These are acceptance criteria; record device verification separately before marking them as passed.

## Shared components

See [How to add a screen](how-to-add-a-screen.md) for the MVVM folder structure,
ViewModel ownership and current navigation flow.

See the [Button Usage Guide](button-usage.md),
[Text Field Usage Guide](text-field-usage.md),
[Dialog Usage Guide](dialog-usage.md), and [Top Toast Guide](toast-usage.md)
for usage and code examples.

Reusable UI lives in `app/app/src/main/java/com/familyconnect/app/ui/`.
`ui/common/theme/Theme.kt` remains the single entry point for colors and SF Pro typography.

All UI views/components whose names start with `App` are common components.
Place them in `ui/common/components/` and reuse them across screens. Reserve the
`App` prefix for shared components; feature-specific views use feature names.

| Location | API | Usage |
|---|---|---|
| `theme/AppSpacing.kt`, `theme/AppShapes.kt`, `theme/AppToastColors.kt` | `AppSpacing`, `AppShapes`, `AppToastColors` | Shared spacing, corner radii and toast colors |
| `components/AppScreenLayout.kt` | `AppHeader`, `AppScreenLayout` | iPhone-style centered navigation title, back chevron and trailing actions; shared scrollable page layout |
| `components/AppButton.kt` | `AppButton`, `AppIconButton` | Seven text-button styles, six icon-button styles, three sizes, optional icons, disabled/loading states |
| `components/AppChoiceChip.kt` | `AppChoiceChip` | Text-only choices with caller-owned selection and disabled state; see [usage](choice-chip-usage.md) |
| `components/AppTextField.kt` | `AppTextField`, `AppPasswordField`, `AppSearchField` | Input, password, validation and search without visible labels |
| `components/AppLoadingOverlay.kt` | `AppLoadingOverlay` | Modal loading overlay with a 20% black scrim and centered looping Lottie |
| `components/AppDialog.kt` | `AppAlertDialog`, `AppConfirmationDialog`, `AppDialog` | Modern neutral alerts and confirm/cancel decisions |
| `components/AppToast.kt`, `components/AppToastState.kt` | `AppToastContainer`, `AppToastHost`, `AppToastState`, `LocalAppToastState` | Flat top feedback: neutral, success, error, warning, info and loading |
| `formatting/AppDateFormat.kt` | `Instant.toDisplayDateTime()` | Localized date/time |

`AppHeader` uses a compact iPhone-style navigation bar: a centered SF Pro
17 sp semibold title, a back chevron and optional trailing actions. There is no
uppercase eyebrow. Titles truncate to one line when space is limited. The bar
uses a 48 dp height to preserve Android touch targets. It uses the shared app
background without elevation.
`AppScreenLayout` owns safe-drawing insets; standalone `AppHeader` callers must
apply system insets in their screen container.

Dialogs are immediate decisions: confirm and cancel actions close the dialog
without a loading state. For asynchronous work, dismiss the dialog first and
show progress in the originating screen or with `AppLoadingOverlay`.

Top toast usage is documented in the
[Toast Usage Guide](toast-usage.md). Toasts use filled semantic backgrounds,
no border or shadow, 16/12 dp horizontal/vertical padding and a two-line message
limit. Dismiss them by swiping left/right; there is no close button or vertical
swipe dismissal. Actions are compact text without padding or press/ripple effects.

Use loading toasts sparingly. Prefer `AppButton(isLoading = true)` for button
operations, inline progress for a section, and `AppLoadingOverlay` (AppLoading)
when the screen must block input. Reserve toast loading for justified nonblocking
background feedback. It is swipe-dismissible and replaceable, so it must not be
the only source of important progress state. Never show toast loading and
`AppLoadingOverlay` for the same operation.

Use `AppLoadingOverlay(isLoading = isLoading)` at screen level. While visible,
it blocks interaction and dismissal by Back or outside taps. Its accessibility
semantics expose a "Loading" label and indeterminate progress, even before the
animation is ready. It plays the bundled
`res/raw/lottie_loading.json` (the Favorite location red loop animation)
continuously at 200 × 200 dp with its original square aspect ratio over a black background
with opacity `0.2`, without additional platform dimming. The component is available for feature integration; the current Home API check
does not mount it or add a demo delay.

Medium buttons use 16 dp horizontal and 8 dp vertical content padding, with a minimum
height of 48 dp. Text fields and search fields use 20 dp horizontal padding and
10 dp vertical padding on the text area, with a minimum height of 48 dp.
Icon buttons fit within that height; they do not receive extra vertical padding.
Fields grow with enlarged text.
Each side with an icon uses 16 dp padding instead of 20 dp; start and end adapt
independently and follow the layout direction. The icon-to-text gap remains 8 dp.
Placeholders provide accessible names through semantics after text is entered.
Input errors remain below the field, with error semantics on the editable control.

`AppTextField` has one filled appearance: a tinted background with fully rounded ends with no
border at rest or while focused. A 1 dp error border appears only for enabled
invalid fields. Error text uses a 20 dp inset. There is no style parameter.
`AppSearchField` retains its filled pill appearance.
Use `AppPasswordField` for passwords. It masks the value by default and provides
a 48 dp show/hide action; visibility state is local to the component,
while the password value remains owned by the screen or ViewModel. The eye action
announces "Show password" or "Hide password" according to its current action.
`AppTextField` and `AppSearchField` accept optional `leadingIcon` and
`trailingIcon` composable slots.
Icons inherit muted colors when disabled and the error color on invalid input.
Decorative icons use a null content description; interactive trailing actions
must provide their own accessible name and enabled state.
See the [Text Field Usage Guide](text-field-usage.md) for plain, leading,
trailing and both-icon previews.

The current Home screen is a map template without group filter chips, with entry points
for messages, moments, capture and settings. The backend health API is not wired
into this screen. The component examples in these docs are visual references, not an
interactive showcase in Home. Sample names and placeholder text are illustrative.

Check empty/valid name submission, search results, disabled/loading buttons,
keyboard actions, selection, TalkBack, enlarged text and system bar insets on a device.
Verify phone, enlarged-text and tablet layouts on a device or emulator.

Tapping non-interactive content or empty space outside a text field clears focus
and hides the keyboard through the shared theme. Child controls retain their own
touch handling, including text selection, buttons and scrolling.

## Component previews

These previews show individual components with a small surrounding margin. They
exclude the status bar, navigation bar, keyboard and unrelated screen content.
Placeholder copy and sample labels illustrate appearance; production copy belongs
to each feature. Crops have been resized for documentation, so use the dp values
in the usage guides rather than measuring the images. A still image does not
verify gestures, animation, accessibility or system insets.

### Buttons

| Style | Preview |
|---|---|
| `Primary` | ![Primary button](./previews/button-primary.png) |
| `Secondary` | ![Secondary button](./previews/button-secondary.png) |
| `Outlined` | ![Outlined button](./previews/button-outlined.png) |
| `Text` | ![Text button](./previews/button-text.png) |
| `TextOnly` | ![TextOnly button](./previews/button-text-only.png) |
| `Elevated` | ![Elevated button](./previews/button-elevated.png) |
| `Destructive` | ![Destructive button](./previews/button-destructive.png) |

See [Button Usage Guide](button-usage.md) for all supported state combinations,
icon-only styles, three sizes, icon placements, width, long labels and 1.5× text.
Button and password previews are rendered from the current Compose components
with the bundled SF Pro fonts; no system bars are included in the render.

### Text fields

![Filled pill text field](./previews/textfield-empty.png)

![Invalid field with helper text](./previews/textfield-error.png)

![Masked password field](./previews/password-hidden.png)

![Search field](./previews/search.png)

See [Text Field Usage Guide](text-field-usage.md) for states and icon placement.

### Dialogs

![Alert dialog](./previews/dialog-alert.png)

![Confirmation dialog](./previews/dialog-confirmation.png)

See [Dialog Usage Guide](dialog-usage.md) for confirmation and dismissal behavior.
Dialog previews include a narrow strip of the dimmed backdrop to retain rounded
corners and shadows. Confirm/cancel actions do not have a loading state.

### Toasts

![Success toast](./previews/toast-success.png)

![Error toast with Retry](./previews/toast-action.png)

See [Toast Usage Guide](toast-usage.md) for all six types, actions and dismissal.
Toast previews show the component only; the host positions it below top safe insets.

### Blocking loading

`AppLoadingOverlay` loops the bundled Lottie at 200 × 200 dp over a 20% black
scrim, ignores system-bar safe areas and blocks interaction. Back and outside
taps do not dismiss it. Use the component code below for integration.

```kotlin
AppLoadingOverlay(isLoading = isSaving)
```

Drive `isSaving` from feature state and clear it on success, failure or cancellation.
Compare loading options in the [Toast Usage Guide](toast-usage.md#7-loading--use-sparingly-and-compare-with-apploading).

### Maintaining previews

- Store component crops in `app/docs/previews/` and use relative image links.
- Place each preview beside the matching variant or state in its usage guide.
  Reuse the same image in this guideline instead of keeping duplicate copies.
- Capture components completely below the status bar and above the navigation
  bar. Reject a capture if system chrome overlaps the component; cropping away
  part of the component is not a valid fix.
- Keep rounded corners, shadows, icons and validation helper text intact. Crop
  away screen headings, demo controls and empty space. For a modal, retain only
  a small backdrop margin around the card or animation.
- Use only complete component captures. Do not use isolated icon glyphs as
  button previews or loading captures taken underneath system tutorial overlays.
- Check every crop visually and verify Markdown links after replacing assets.
  Keep the documented tokens and behavior aligned with the implementation.

## Product interaction principles

The UI follows the product requirements in `docs/srs/`:

- Location sharing is always explicit and user-controlled. Do not start sharing
  by opening a map, viewing a profile, opening a chat, or granting permission.
  Provide a clear Stop action and show the sharing state, captured time,
  freshness, accuracy and any degraded state when location is displayed.
- A location attached to a message or moment is a snapshot, not live tracking.
  Label its captured time and let the user preview and confirm before sending.
  Permission denial must not block chat, moments or other non-location features;
  offer Settings guidance where appropriate.
- Treat offline work as a visible state. Keep queued, sending, sent and failed
  actions distinguishable, provide retry, and never show success feedback before
  the server confirms the operation.
- Privacy and access decisions must be understandable in the UI. Show the
  audience for shared content, require confirmation for destructive or help/SOS
  actions, and never imply that already-seen or captured data can be withdrawn.
  Help/SOS copy must state that instant delivery is not guaranteed and that it
  does not replace emergency services.
- Use inline or screen-local state for persistent errors and important status.
  Use dialogs for decisions and toasts only for temporary feedback; critical
  information must remain visible after a toast disappears.

## Button styles

Use `style = AppButtonStyle.Primary` (default), `Secondary`, `Outlined`, `Text`,
`TextOnly`, `Elevated` or `Destructive`. The former `isSecondary` flag is replaced by `style`.
Use `Destructive` for destructive actions; confirmation belongs to the feature.
Use `TextOnly` only for compact actions such as a toast retry; it has no padding,
minimum height, ripple, splash or press animation and is not available as an
`AppIconButton` style; that API maps `TextOnly` to `Text`.
`TextOnly` ignores `size` and icon slots. It disables clicks when loading or when
`enabled = false`, without displaying a spinner.

`size = AppButtonSize.Small`, `Medium` (default), or `Large` sets padding to
12/6, 16/8 or 20/12 dp horizontally/vertically. Small and medium keep a 48 dp
minimum touch height; large uses 56 dp. Text buttons can grow with font size.
Use `Modifier.fillMaxWidth()` when a full-width action is appropriate.

`AppButton` accepts optional `leadingIcon` and `trailingIcon` composable slots.
Decorative icons use a null content description because the text names the action.
`AppIconButton` requires icon content with an accessible `contentDescription` and
supports its six icon-button styles, sizes and states. The component sizes icons and spinners to 18/20/24 dp for
Small/Medium/Large, with 12/14/16 sp text and 6/8/10 dp icon-to-text gaps.
Do not put a separate clickable inside an icon slot.

For the six regular styles, `isLoading` blocks clicks, exposes indeterminate progress and retains the style's
active colors. `enabled = false` disables the action and uses muted colors.
The spinner inherits the button content color, including white on dark/red fills.
Shared buttons suppress Material ripple. Except for `TextOnly`, pressing scales
them to 96% and moves them down 2 dp over 100 ms; Elevated also lowers its shadow.

The [Button Usage Guide](button-usage.md) documents all styles, sizes,
icon placements and enabled/loading/disabled behavior. Static crops show selected
appearances; interactions and accessibility require device verification.

Secondary buttons use a warm golden yellow background (`#F6CE60`) with dark
text (`#332B18`),
distinct from the charcoal primary button (`#262626`).

