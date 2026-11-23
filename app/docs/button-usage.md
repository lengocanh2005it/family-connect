# Button Usage Guide

The shared button components are `AppButton` (text with optional icons) and
`AppIconButton` (icon only). `AppButton` supports **7 styles** and `AppIconButton`
supports **6 icon-button styles**, both support **3 sizes**, loading,
disabled states, and a press animation.

## 1. Getting Started

Place buttons inside `FamilyConnectTheme`. The examples below belong in a
`@Composable` function; pass the screen's action callback to `onClick`.

```kotlin
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.familyconnect.app.common.components.AppButton
import com.familyconnect.app.common.components.AppButtonSize
import com.familyconnect.app.common.components.AppButtonStyle
import com.familyconnect.app.common.components.AppIconButton

@Composable
fun SaveAction(onSave: () -> Unit) {
    AppButton(
        text = "Save changes",
        onClick = onSave,
        modifier = Modifier.fillMaxWidth(),
    )
}
```

`AppButton` defaults to `Primary`, `Medium`, `enabled = true`,
`isLoading = false`, no icons, and a width that wraps its content.
`AppIconButton` uses the same defaults except its style is **Text**;
The `icon` content is required; put its accessible name in the child icon's
`contentDescription`.

## 2. Button Styles

### Primary — Main Action

```kotlin
AppButton(
    text = "Save changes",
    onClick = onSave,
    style = AppButtonStyle.Primary,
)
```

**Use for:** saving, continuing, confirming, or the most important action in a
content area. Charcoal background (`#262626`) with white text. You can omit
`style` because Primary is the default. Keep one clearly dominant action in a
group of controls.

### Secondary — Prominent Supporting Action

```kotlin
AppButton(
    text = "Invite member",
    onClick = onInvite,
    style = AppButtonStyle.Secondary,
)
```

**Use for:** supporting actions that need emphasis, such as inviting a member or
retrying. Golden background (`#F6CE60`) with dark text (`#332B18`). Select a style
based on the action's role instead of hardcoding colors in the screen.

### Outlined — Bordered Button

```kotlin
AppButton(
    text = "Cancel",
    onClick = onCancel,
    style = AppButtonStyle.Outlined,
)
```

**Use for:** alternative actions beside a primary button, canceling, or editing.
The background is transparent with a 1 dp border. Ensure sufficient contrast
against the content behind it.

### Text — Low-Emphasis Action

```kotlin
AppButton(
    text = "Skip",
    onClick = onSkip,
    style = AppButtonStyle.Text,
)
```

**Use for:** skipping, viewing more, or other low-priority actions. Transparent
background without a border. It retains a minimum 48 dp touch target; use inline links
for navigation embedded in a paragraph.

### TextOnly — Plain Text Action

```kotlin
AppButton(
    text = "Retry",
    onClick = onRetry,
    style = AppButtonStyle.TextOnly,
)
```

**Use for:** compact plain-text actions where a normal text button would carry
too much layout, such as a retry action inside a toast. There is no padding,
minimum height, border, fill, ripple, splash or press animation. The text wraps
only as needed and keeps Compose's button-role semantics. This style is intended
for `AppButton`; `AppIconButton` uses the six icon-button styles only.

### Elevated — Button with a Shadow

```kotlin
AppButton(
    text = "Open map",
    onClick = onOpenMap,
    style = AppButtonStyle.Elevated,
)
```

**Use for:** actions that need separation from the background, such as controls
over a map. White background with charcoal text. Pressing lowers the shadow to
0 dp to reinforce the pressed appearance.

### Destructive — Destructive Action

```kotlin
AppButton(
    text = "Delete location",
    onClick = onRequestDeleteConfirmation,
    style = AppButtonStyle.Destructive,
)
```

**Use for:** deleting data, leaving a group, or actions that are difficult to undo.
Red background (`#B3261E`) with white text. The component supplies the appearance;
the feature's callback must handle confirmation before performing the action.

## 3. AppIconButton — Icon-Only Button

`AppIconButton` supports the same six styles and three sizes as `AppButton`.

```kotlin
AppIconButton(
    onClick = onInvite,
    style = AppButtonStyle.Secondary,
    size = AppButtonSize.Medium,
) {
    Icon(Icons.Default.Add, contentDescription = "Add member")
}
```

**Use for:** familiar toolbar actions or compact areas. Provide a specific action
name in the child icon's `contentDescription` for TalkBack; `AppIconButton` does
not expose a separate `contentDescription` parameter. The component sizes the icon for
you; pass `Icon(...)` without a fixed size. Do not add a separate `clickable`
inside the icon. Prefer a text button if the icon's meaning is unclear.

## 4. Sizes


| Size | AppButton horizontal / vertical padding | Minimum height | AppIconButton | Text typography |
|---|---|---|---|---|
| `Small` | 12 / 6 dp | 48 dp | 48 × 48 dp | `labelMedium` |
| `Medium` (default) | 16 / 8 dp | 48 dp | 48 × 48 dp | `labelLarge` |
| `Large` | 20 / 12 dp | 56 dp | 56 × 56 dp | `labelLarge`, 16 sp / 24 sp line height |

```kotlin
AppButton("Save", onSave, size = AppButtonSize.Small)
AppButton("Save", onSave, size = AppButtonSize.Medium)
AppButton("Save", onSave, size = AppButtonSize.Large)
```

**Use for:** Small in compact areas, Medium for regular actions, and Large for
prominent calls to action. Small retains a minimum 48 dp touch target. Text
buttons can grow with larger fonts or wrapped labels; avoid fixed heights.

| Size | Text | Icon / spinner | Icon-to-text gap |
|---|---|---|---|
| Small | 12 sp | 18 dp | 6 dp |
| Medium | 14 sp | 20 dp | 8 dp |
| Large | 16 sp | 24 dp | 10 dp |

## 5. Enabled, Loading, and Disabled

Loading and disabled states are shown by the component API below.

| enabled | isLoading | Appearance | Calls onClick? |
|---|---|---|---|
| `true` | `false` | Active colors and regular text/icon | Yes |
| `true` | `true` | Active colors, spinner before the text | No |
| `false` | `false` | Disabled colors and regular text/icon | No |
| `false` | `true` | Disabled colors with a spinner | No |

```kotlin
// Loading already blocks repeat taps; enabled reflects form requirements.
AppButton(
    text = if (isSaving) "Saving" else "Save changes",
    onClick = onSave,
    enabled = canSave,
    isLoading = isSaving,
)

AppIconButton(
    onClick = onInvite,
    enabled = canInvite,
    isLoading = isInviting,
) {
    Icon(Icons.Default.Add, contentDescription = "Add member")
}
```

**Note:** setting `enabled = !isSaving` solely to block loading taps is unnecessary
and switches the button to disabled colors. Keep `enabled = canSave` when there
is a separate business requirement. Reset loading when the request completes or
fails.

The spinner matches the icon size (18/20/24 dp), uses a 2 dp stroke, and inherits
the button's content color. During loading, `AppButton` hides both icons and
inserts a spinner before its text, even when no icon was provided.
`AppIconButton` replaces its icon with the spinner. Loading buttons expose
indeterminate progress semantics for accessibility.

## 6. Leading, Trailing, and Both Icons

Each placement is captured separately at Medium size. The icon-to-text gap is
6/8/10 dp for Small/Medium/Large. Text remains visible while loading.

```kotlin
// Leading icon.
AppButton(
    text = "Add member",
    onClick = onInvite,
    leadingIcon = { Icon(Icons.Default.Add, contentDescription = null) },
)

// Trailing icon.
AppButton(
    text = "Add member",
    onClick = onInvite,
    trailingIcon = { Icon(Icons.Default.Add, contentDescription = null) },
)

// Both icon slots.
AppButton(
    text = "Add member",
    onClick = onInvite,
    leadingIcon = { Icon(Icons.Default.Add, contentDescription = null) },
    trailingIcon = { Icon(Icons.Default.Add, contentDescription = null) },
)
```

**Use for:** leading icons identify an action; trailing icons communicate a
direction or outcome. Use both only when each serves a distinct purpose. The
preview uses the same plus icon to demonstrate the two slots. Set decorative
icons' `contentDescription` to `null` because the text already names the action.
Do not make an icon a separate action inside the button.

## 7. Width, Long Labels, and Large Text

```kotlin
// Wrap content — the default.
AppButton("Save", onSave)

// Fill the parent container's width.
AppButton("Save changes", onSave, modifier = Modifier.fillMaxWidth())
```

**Use for:** full-width actions at the end of a form, or content-width buttons in
toolbars and action groups. `Modifier.fillMaxWidth()` fills the parent, which may
be narrower than the screen. Apply screen padding on the surrounding container.



Long labels wrap when space is limited. Keep action labels short and avoid a
fixed `height()` so text buttons can grow with font scale. `AppIconButton` uses
the selected size; it is intended for an icon rather than a text label.

## 8. Press Animation

Both components and all styles use the same effect: scale down to **96%** and
move down **2 dp** over **100 ms**, returning to normal on release or cancellation.
`Elevated` also lowers its shadow to 0 dp. Buttons have no ripple or shimmer.
The animation is built in; screens do not need an extra animation modifier.

```kotlin
// The press animation is already included.
AppButton("Continue", onContinue)
```

Disabled and loading buttons do not accept presses or trigger this animation.
A press animation cannot be verified from static documentation. Inspect press,
release, and drag-to-cancel behavior on a device.

## 9. API and Supported Behavior

| Parameter | AppButton | AppIconButton | Notes |
|---|---|---|---|
| `text` | Required | Not available | Action label |
| Accessible name | Uses visible text | Supply on the child icon | `AppIconButton` has no separate description parameter |
| `onClick` | Required | Required | Callback supplied by the feature |
| `modifier` | Supported | Supported | Defaults to `Modifier` |
| `style` | Defaults to `Primary` | Defaults to `Text` | Seven `AppButtonStyle` values for `AppButton`; six icon-button styles |
| `size` | Defaults to `Medium` | Defaults to `Medium` | Three `AppButtonSize` values |
| `enabled` | Supported | Supported | Defaults to `true` |
| `isLoading` | Supported | Supported | Defaults to `false` |
| `leadingIcon`, `trailingIcon` | Supported | Not available | Optional composable slots |
| `icon` | Not available | Required | Trailing composable content |

The components do not currently provide selected/toggle states, badges, or
per-instance color parameters. Use the available styles and keep business state
in the screen or ViewModel.

