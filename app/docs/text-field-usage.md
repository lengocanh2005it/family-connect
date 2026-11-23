# Text Field Usage Guide

The shared input components are `AppTextField`, `AppPasswordField` and `AppSearchField`.
`AppTextField` uses one **filled appearance**, with validation, disabled states,
keyboard options, visual transformations, and optional leading/trailing icons.
`AppSearchField` is a filled pill for search, with the same icon slots.
`AppPasswordField` is the password-specific version of `AppTextField`: it masks
the value by default and includes a show/hide button.
For a trailing `AppIconButton`, use `trailingPadding = 4.dp`. This keeps the
button close to the field edge while preserving the button's 48 dp touch target.
Use `trailingTextOffset = 12.dp` only when the text also needs to align with the
content position of an ordinary trailing icon.

See [UI Guidelines](ui-guidelines.md) for shared styling and preview conventions.

## 1. Getting Started

Place fields inside `FamilyConnectTheme` and keep their value in screen state.
The component calls `onValueChange`; the screen owns and updates the value.
Import shared fields from `com.familyconnect.app.common.components`.
Use `AppTextField` for forms, `AppPasswordField` for passwords and
`AppSearchField` for search queries.

```kotlin
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.familyconnect.app.common.components.AppTextField

@Composable
fun DisplayNameInput() {
    var name by rememberSaveable { mutableStateOf("") }
    AppTextField(
        value = name,
        onValueChange = { name = it },
        placeholder = "Display name",
    )
}
```

Defaults: filled appearance, enabled, single line, no error, no icons and no visual
transformation. Both components fill the available parent width. Put screen
padding on the surrounding container; avoid fixed field heights.

## 2. Filled Appearance

![Empty filled pill text field](./previews/textfield-empty.png)

![Populated filled pill text field](./previews/textfield-populated.png)

```kotlin
AppTextField(name, onNameChange, "Display name")
```

The field uses a 50% blend of `surfaceContainerLow` and `surfaceVariant`
(`#F1F1EC`) with fully rounded ends. It has no border at rest or while focused.
The cursor uses the default Compose thickness and blinking behavior, with the
theme primary color (error color on invalid input). A 1 dp error border appears
only when enabled and `error` is non-null. Disabled background
and content are muted. Colors come from `FamilyConnectTheme`.
There is no style parameter.

## 3. Leading, Trailing, and Both Icons

Leading icon:

![Filled field with a leading person icon](./previews/textfield-leading.png)

Trailing icon:

![Filled field with a trailing check icon](./previews/textfield-trailing.png)

Both icons:

![Filled field with leading and trailing icons](./previews/textfield-both.png)


The snippets below run
inside a composable with `name` and `onNameChange` supplied by the screen.
Add these imports for the decorative icons:

```kotlin
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
```

```kotlin
AppTextField(
    value = name,
    onValueChange = onNameChange,
    placeholder = "Display name",
    leadingIcon = { Icon(Icons.Default.Person, contentDescription = null) },
)

AppTextField(
    value = name,
    onValueChange = onNameChange,
    placeholder = "Display name",
    trailingIcon = { Icon(Icons.Default.Check, contentDescription = null) },
)

AppTextField(
    value = name,
    onValueChange = onNameChange,
    placeholder = "Display name",
    leadingIcon = { Icon(Icons.Default.Person, contentDescription = null) },
    trailingIcon = { Icon(Icons.Default.Check, contentDescription = null) },
)
```

**Use for:** leading icons identify the input; trailing icons communicate an
outcome or provide a separate action. The check marks in the previews are
illustrative; the component does not perform validation automatically.
Icons inherit muted color while disabled and the error color on invalid input.

Decorative icons use `contentDescription = null`; the field already has an
accessible name from its placeholder. For an action, use a Material `IconButton`
in the slot, provide an accessible action name and at least a 48 dp touch target,
and pass the field's enabled state to the action. Icon slots are not automatically
disabled by the parent field. Larger slot content can increase the field height.

## 4. Padding, Height, and Large Text

| Component | Start/end without icon | Side with icon | Text top/bottom | Minimum field height |
|---|---|---|---|---|
| Filled | 20 dp | 16 dp | 10 dp | 48 dp |
| Search | 20 dp | 16 dp | 10 dp | 48 dp |

Each side adapts independently: a leading icon reduces only start padding;
a trailing icon reduces only end padding. Start/end follow layout direction.
The icon-to-text gap stays **8 dp**. Error text has a 4 dp gap below the field
and uses a 20 dp inset.
Vertical padding applies only to the text area. A 48 dp icon button fits inside
the minimum field height without adding another 20 dp of vertical padding.

Fields use `bodyLarge` with SF Pro. Enabled placeholders use `onSurfaceVariant`
at 94% opacity. Height grows with font size; text remains
single line and scrolls horizontally during editing when it exceeds the width.
The component does not provide a size enum or multiline input.

## 5. Validation, Focus, and Disabled State

Focused:

![Focused field with a cursor and no focus border](./previews/textfield-focused.png)

Error, including the helper message:

![Invalid field with complete error text](./previews/textfield-error.png)

Disabled:

![Disabled field with muted content and icons](./previews/textfield-disabled.png)

Validation belongs to the screen. Set `error` to a message on invalid input
and to `null` when valid; an empty string still counts as an error.

The example validates on submit, shows an error only after the first attempt,
and passes the trimmed name to the screen's save callback. `isSaving` disables
editing and prevents duplicate submissions.

```kotlin
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import com.familyconnect.app.common.components.AppButton
import com.familyconnect.app.common.components.AppTextField

@Composable
fun NameForm(isSaving: Boolean, onSave: (String) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AppTextField(
            value = name,
            onValueChange = { name = it },
            placeholder = "Display name",
            enabled = !isSaving,
            error = if (submitted && name.isBlank()) "Please enter a display name." else null,
        )
        AppButton(
            text = "Save name",
            onClick = {
                submitted = true
                if (name.isNotBlank()) onSave(name.trim())
            },
            isLoading = isSaving,
        )
    }
}
```

| State | Behavior |
|---|---|
| Empty | Placeholder is visible |
| Populated | Value replaces the placeholder; accessible name remains |
| Focused | Text cursor appears; no focus border |
| Error | Error indicator, cursor and icon color; message and error semantics |
| Disabled | Editing stops and content is muted |

The error border and icons use the error color. Disabled fields have no border
and their icons use muted colors. If an error remains while disabled,
the message and error semantics remain present. Clearing the error is the
caller's responsibility. The shared theme clears focus and hides the keyboard
when non-interactive content outside the field is tapped.

## 6. Keyboard and Visual Transformation

`AppTextField` forwards keyboard options, actions and visual transformation to
the editable control. Use keyboard types to improve input; the caller still
validates the value.

### Email and Done Action

```kotlin
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import com.familyconnect.app.common.components.AppTextField

@Composable
fun EmailInput(email: String, onEmailChange: (String) -> Unit) {
    val focusManager = LocalFocusManager.current
    AppTextField(
        value = email,
        onValueChange = onEmailChange,
        placeholder = "Email",
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Email,
            imeAction = ImeAction.Done,
        ),
        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
    )
}
```

For a multi-field form, use `ImeAction.Next` and handle it with
`KeyboardActions(onNext = { focusManager.moveFocus(FocusDirection.Next) })`.
Import `FocusDirection` from `androidx.compose.ui.focus`. Keep field order in
composition consistent with the intended navigation order.

### Password Input

The previews below use the current `AppPasswordField`, bundled SF Pro, Lucide
lock/eye icons and the same sample password `Family123!`. The leading lock is
20 dp; the trailing `AppIconButton` has a 48 dp touch area. The password field
keeps `trailingPadding = 4.dp` and `trailingTextOffset = 0.dp`.

| Case | Preview |
|---|---|
| Empty; placeholder and show-password icon | ![Empty password field](./previews/password-empty.png) |
| Hidden by default | ![Masked Family123! with Lucide eye icon](./previews/password-hidden.png) |
| Visible after toggling | ![Visible Family123! with Lucide eye-off icon](./previews/password-visible.png) |
| Error; full helper text retained | ![Password validation error with red border, lock and helper text](./previews/password-error.png) |
| Disabled; masked value and muted controls | ![Disabled password field](./previews/password-disabled.png) |
| Font scale 1.5× | ![Password field at 1.5 times font scale](./previews/password-large-text.png) |

Visibility starts hidden; toggling it does not change the password value.

```kotlin
import androidx.compose.runtime.Composable
import com.familyconnect.app.common.components.AppPasswordField

@Composable
fun PasswordInput(password: String, onPasswordChange: (String) -> Unit) {
    AppPasswordField(
        value = password,
        onValueChange = onPasswordChange,
        placeholder = "Password",
    )
}
```

The caller owns the password; only visibility is local to `AppPasswordField`.
The component hides the value initially, uses the password keyboard type by
default, and adds a lock icon and 48 dp show/hide button. Its trailing slot uses `trailingPadding = 4.dp`;
`trailingTextOffset` keeps the default of 0 dp. A trailing button
does not add extra text-to-icon spacing.
The lock icon is decorative and follows field validation colors. The eye action
uses `AppIconButton` colors, so it retains the button color on an invalid field.
The lock, eye and eye-off icons use the bundled Lucide dependency.
The current eye icon has a null `contentDescription`; add localized
"Show password" / "Hide password" descriptions before accessibility sign-off.
The eye button retains a 48 dp touch target inside the field. Text can increase
field height at larger font scales.
Visual transformation changes only the rendered value; it does not encrypt or
validate the stored text. Keep password state in the screen or ViewModel as
appropriate for the feature.

## 7. AppSearchField — Search Input

![Populated search field with decorative search and check icons](./previews/search.png)

The preview shows decorative search/check slots with the sample query
`AppTextField`. The integration example below uses a clickable clear action
instead of the decorative check; clear behavior belongs to the caller.

The screen supplies the query. A leading icon identifies search; a trailing
button clears a non-empty query. The clear button is optional.

```kotlin
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import com.familyconnect.app.common.components.AppSearchField

@Composable
fun ComponentSearch(query: String, onQueryChange: (String) -> Unit) {
    AppSearchField(
        value = query,
        onValueChange = onQueryChange,
        placeholder = "Search components",
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
        trailingIcon = if (query.isNotEmpty()) {
            {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Default.Close, contentDescription = "Clear search")
                }
            }
        } else null,
    )
}
```

**Use for:** filtering a list or entering a search query. The caller performs
filtering, debouncing or network requests; the field only handles input.
The filled pill has no border, including while focused. Unlike `AppTextField`,
its public API does not expose error, enabled, keyboard options/actions
or visual transformation. Use `AppTextField` when those options are required. Leading/trailing icons are optional.

## 8. API and Supported Behavior

| Parameter | AppTextField | AppPasswordField | AppSearchField |
|---|---|---|---|
| `value`, `onValueChange`, `placeholder` | Required | Required | Required |
| `modifier` | Supported; defaults to `Modifier` | Supported; defaults to `Modifier` | Supported; defaults to `Modifier` |
| `error` | Optional message; defaults to null | Optional message; defaults to null | Not exposed |
| `enabled` | Defaults to true | Defaults to true | Not exposed |
| `keyboardOptions` | Defaults to KeyboardOptions.Default | Password keyboard by default | Not exposed |
| `keyboardActions` | Defaults to KeyboardActions.Default | Supported | Not exposed |
| `visualTransformation` | Defaults to None | Hidden/visible state managed internally | Not exposed |
| `leadingIcon` | Optional composable slot | Lock icon by default; can be replaced or set to null | Optional composable slot |
| `trailingIcon` | Optional composable slot | Managed show/hide button | Optional composable slot |
| `trailingPadding` | Defaults to 16 dp | Defaults to 4 dp | Defaults to 16 dp |
| `trailingTextOffset` | Defaults to 0 dp | Defaults to 0 dp | Defaults to 0 dp |

## 9. Integration Notes

- Keep a single source of truth for each value: screen state or ViewModel state.
  Bind that state to `value` and update it from `onValueChange`. The field does
  not save or submit data by itself.
- Apply outer spacing to the parent or `modifier`; internal padding is built in.
  Both components fill their parent's width. Constrain the parent for a narrow
  field and avoid a fixed height so larger text can fit.
- Pass localized strings for placeholders, errors and action descriptions in
  production. English literals in this guide keep the examples self-contained.
- Provide a meaningful, non-empty placeholder: it remains the field's accessible
  name after text is entered. An optional visible label belongs to the screen.
- Use `null` to clear an error. Do not pass an empty string for a valid field.
- Keep actions in icon slots accessible and explicitly disable them when the
  field is disabled. The field does not manage a slot's click behavior.

