# Dialog Usage Guide

The shared dialog components are `AppAlertDialog`, `AppConfirmationDialog`,
and the lower-level `AppDialog`.

See [UI Guidelines](ui-guidelines.md) for shared styling. Preview copy is
illustrative; use feature-specific, localized titles and actions.

## Alert

![Alert dialog with a primary OK action](./previews/dialog-alert.png)

Use `AppAlertDialog` for a short acknowledgment that does not require a choice.

```kotlin
var showAlert by remember { mutableStateOf(false) }

if (showAlert) {
    AppAlertDialog(
        title = "Connection restored",
        text = "Your changes have been synced successfully.",
        onConfirm = { showAlert = false },
        onDismissRequest = { showAlert = false },
    )
}
```

The default confirm label is `OK`. The dialog may be dismissed by its action,
Back, or tapping outside.

## Confirmation

![Confirmation dialog with primary confirm and outlined cancel](./previews/dialog-confirmation.png)

Use `AppConfirmationDialog` when the user must choose between canceling and
confirming an action.

```kotlin
var showConfirmation by remember { mutableStateOf(false) }

if (showConfirmation) {
    AppConfirmationDialog(
        title = "Delete message?",
        text = "This message will be removed for everyone.",
        confirmText = "Delete",
        dismissText = "Cancel",
        destructive = true,
        onConfirm = {
            showConfirmation = false
            deleteMessage()
        },
        onDismissRequest = { showConfirmation = false },
    )
}
```

### Destructive confirmation

![Destructive confirmation with red confirm and outlined cancel](./previews/dialog-destructive.png)

The code example above uses this destructive variant. For the neutral preview
at the start of this section, omit `destructive` or set it to `false`.

Set `destructive = true` for irreversible or difficult-to-undo actions. A
destructive confirmation uses the existing red `Destructive` button style. Other
confirmations use the primary style.

Use `confirmEnabled` to enforce form or precondition requirements. Confirm
and cancel actions close the dialog immediately; dialog buttons must not enter
a loading state. Show progress after dismissal in the screen or with a blocking
overlay only when the feature design requires it.

## Appearance

Dialogs use the shared 24 dp card shape, a flat low-elevation surface, SF Pro
typography, and the existing `AppButton` styles.

| Property | Value |
|---|---|
| Maximum dialog width | 328 dp |
| Horizontal screen margin | 24 dp |
| Content horizontal padding | 20 dp |
| Top / bottom padding | 24 / 16 dp |
| Title typography | SF Pro `headlineSmall` |
| Body typography | SF Pro `bodyLarge` |
| Card corners | `AppShapes.card`, 24 dp |
| Shadow elevation | 2 dp |
| Background dim | 20% |

The title and body are centered and grow with Dynamic Text. When content exceeds
the available height, it scrolls while the action buttons remain visible. Alert dialogs use
one full-width primary or destructive button. Confirmation dialogs use two
buttons in a horizontal row with equal weight: the confirm button on the left
and outlined cancel button on the right.

Dialogs dismiss from Back or an outside tap by default. The cancel button calls
the optional `onDismiss`, then `onDismissRequest`. Pass localized title,
message and action labels from each feature.
