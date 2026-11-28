# Choice Chip Usage

Use `AppChoiceChip` from `ui/common/components/AppChoiceChip.kt` for compact choices.
It uses the shared pill shape, SF Pro typography, a charcoal selected background
and a white unselected background. Disabled colors and selection semantics come
from Material 3 `FilterChip`, including its minimum 48 dp touch target.

The screen or ViewModel owns selection. For a single choice, update the selected
value rather than toggling each chip independently:

```kotlin
var selectedOption by rememberSaveable { mutableStateOf("Group") }

FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    listOf("Group", "Direct").forEach { option ->
        AppChoiceChip(
            text = option,
            selected = selectedOption == option,
            onClick = { selectedOption = option },
        )
    }
}
```

`modifier` and `enabled` are optional. Choice chips display text only.
Keep Material's minimum touch target enabled and allow the parent layout to wrap
on narrow screens or with enlarged text. No fixed width or height is required.

Android Studio preview shows selected, unselected and both disabled states.
