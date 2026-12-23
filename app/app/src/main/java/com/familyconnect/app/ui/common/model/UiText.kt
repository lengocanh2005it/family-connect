package com.familyconnect.app.ui.common.model

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

/**
 * A piece of UI text identified by a string resource id plus optional format arguments.
 * ViewModels hold [UiText] instead of finished strings so the text follows a language change.
 * Arguments may themselves be [UiText]; [resolve] resolves them recursively.
 */
data class UiText(
    @StringRes val id: Int,
    val args: List<Any> = emptyList(),
) {
    constructor(@StringRes id: Int, vararg args: Any) : this(id, args.toList())
}

/** Resolve in a composable, following the current app language. Nested UiText args are resolved recursively. */
@Composable
fun UiText.resolve(): String = stringResource(id, *resolveArgs().toTypedArray())

/** Resolve with an explicit context (for services, notifications, below Android 13). Nested UiText args are resolved recursively. */
fun UiText.resolve(context: Context): String = context.getString(id, *resolveArgs(context).toTypedArray())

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
