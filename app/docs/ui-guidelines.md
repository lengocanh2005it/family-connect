# UI Guidelines

This document defines the shared UI theme for every FamilyConnect Android screen.

## Theme

FamilyConnect uses **light mode only**, including when Android is set to dark mode. There is no dark palette or theme switch in Settings. System dark mode and wallpaper-based dynamic colors must not override the app palette.

| Role | Color | Material 3 tokens |
|---|---|---|
| App background and default surface | `#F7F7F5` | `background`, `surface` |
| Default text and surface content | `#262626` | `onBackground`, `onSurface`, `onSurfaceVariant` |

- Use the shared `FamilyConnectTheme` in `app/app/src/main/java/com/familyconnect/app/core/ui/Theme.kt`. Screens use `MaterialTheme.colorScheme` instead of repeating hex values.
- The root `Surface` paints the app background and provides the default content color. Components with their own semantic colors, such as buttons and errors, retain their Material 3 color roles.
- The Android window background matches the app background, and automatic force-dark is disabled in `app/app/src/main/res/values/themes.xml`.
- Status and navigation bars use dark icons on the light app background, configured in `MainActivity.kt`.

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

See the [Button Usage Guide](button-usage.md),
[Text Field Usage Guide](text-field-usage.md),
[Dialog Usage Guide](dialog-usage.md), and [Top Toast Guide](toast-usage.md)
for usage and code examples.

Reusable UI lives in `app/app/src/main/java/com/familyconnect/app/common/`.
`core/ui/Theme.kt` remains the single entry point for colors and SF Pro typography.

All UI views/components whose names start with `App` are common components.
Place them in `common/components/` and reuse them across screens. Reserve the
`App` prefix for shared components; feature-specific views use feature names.

| Location | API | Usage |
|---|---|---|
| `theme/AppTokens.kt` | `AppSpacing`, `AppShapes` | Shared spacing and corner radii |
| `components/AppButton.kt` | `AppButton`, `AppIconButton` | Seven text-button styles, six icon-button styles, three sizes, optional icons, disabled/loading states |
| `components/AppTextField.kt` | `AppTextField`, `AppPasswordField`, `AppSearchField` | Input, password, validation and search without visible labels |
| `components/AppLoadingOverlay.kt` | `AppLoadingOverlay` | Modal loading overlay with a 20% black scrim and centered looping Lottie |
| `components/AppDialog.kt` | `AppAlertDialog`, `AppConfirmationDialog`, `AppDialog` | Modern neutral alerts and confirm/cancel decisions |
| `components/AppToast.kt` | `AppToastContainer`, `AppToastHost`, `AppToastState`, `LocalAppToastState` | Flat top feedback: neutral, success, error, warning, info and loading |
| `formatting/AppDateFormat.kt` | `Instant.toDisplayDateTime()` | Localized date/time |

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
it blocks interaction and dismissal by Back or outside taps. It plays the bundled
`res/raw/lottie_loading.json` (the Favorite location red loop animation)
continuously at 220 × 220 dp with its original square aspect ratio over a black background
with opacity `0.2`, without additional platform dimming. The home API check shows
it until the request succeeds or fails.
Debug builds keep this demo overlay visible for at least 10 seconds so the
animation can be inspected; release builds do not add this delay.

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
an accessible 48 dp show/hide action; visibility state is local to the component,
while the password value remains owned by the screen or ViewModel.
`AppTextField` and `AppSearchField` accept optional `leadingIcon` and
`trailingIcon` composable slots.
Icons inherit muted colors when disabled and the error color on invalid input.
Decorative icons use a null content description; interactive trailing actions
must provide their own accessible name and enabled state.
The home showcase includes plain, leading, trailing and both-icon versions of
the filled text field.

The starter home screen demonstrates buttons, form validation and search, with the
existing backend health check. Sample names are local preview state, not server data.
AppContent and AppStates and their showcase examples have been removed.

Check empty/valid name submission, search results, disabled/loading buttons,
keyboard actions, selection, TalkBack, enlarged text and system bar insets on a device.
Verify phone, enlarged-text and tablet layouts on a device or emulator.

Tapping non-interactive content or empty space outside a text field clears focus
and hides the keyboard through the shared theme. Child controls retain their own
touch handling, including text selection, buttons and scrolling.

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
`AppIconButton` style.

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

`isLoading` blocks clicks, exposes indeterminate progress and retains the style's
active colors. `enabled = false` disables the action and uses muted colors.
The spinner inherits the button content color, including white on dark/red fills.
Native Material buttons retain pressed, focus, hover and ripple behavior.

The showcase includes all styles in enabled/loading/disabled states, all sizes,
both icon placements and icon-only variants. Its buttons only show sample feedback.

Secondary buttons use a warm golden yellow background (`#F6CE60`) with dark
text (`#332B18`),
distinct from the charcoal primary button (`#262626`).

