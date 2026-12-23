package com.familyconnect.app.ui.common.model

import android.content.Context
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource

/**
 * A piece of UI text identified by a string resource id plus optional format arguments.
 * ViewModels hold [UiText] instead of finished strings so the text follows a language change.
 * Arguments may themselves be [UiText]; [resolve] resolves them recursively.
 */
data class UiText(
    val id: Int,
    val args: List<Any> = emptyList(),
    val quantity: Int? = null,
) {
    constructor(@StringRes id: Int, vararg args: Any) : this(id, args.toList())

    companion object {
        fun plural(@PluralsRes id: Int, quantity: Int, vararg args: Any) = UiText(id = id, args = args.toList(), quantity = quantity)
    }
}

/** Resolve in a composable, following the current app language. Nested UiText args are resolved recursively. */
@Composable
fun UiText.resolve(): String = quantity?.let {
    if (args.isEmpty()) pluralStringResource(id, it) else pluralStringResource(id, it, *resolveArgs().toTypedArray())
} ?: if (args.isEmpty()) stringResource(id) else stringResource(id, *resolveArgs().toTypedArray())

/** Resolve with an explicit context (for services, notifications, below Android 13). Nested UiText args are resolved recursively. */
fun UiText.resolve(context: Context): String = quantity?.let {
    if (args.isEmpty()) context.resources.getQuantityString(id, it)
    else context.resources.getQuantityString(id, it, *resolveArgs(context).toTypedArray())
} ?: if (args.isEmpty()) context.getString(id) else context.getString(id, *resolveArgs(context).toTypedArray())

@Composable
private fun UiText.resolveArgs(): List<Any> = args.map { arg ->
    when (arg) {
        is UiText -> arg.resolve()
        else -> arg
    }
}

private fun UiText.resolveArgs(context: Context): List<Any> = args.map { arg ->
    when (arg) {
        is UiText -> arg.resolve(context)
        else -> arg
    }
}
