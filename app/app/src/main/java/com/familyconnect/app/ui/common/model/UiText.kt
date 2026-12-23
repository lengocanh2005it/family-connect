package com.familyconnect.app.ui.common.model

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource

/**
 * A piece of UI text identified by a string resource id plus optional format arguments.
 * ViewModels hold [UiText] instead of finished strings so the text follows a language change.
 */
data class UiText(
    @StringRes val id: Int,
    val args: List<Any> = emptyList(),
) {
    constructor(@StringRes id: Int, vararg args: Any) : this(id, args.toList())
}

/** Resolve in a composable, following the current app language. */
@Composable
fun UiText.resolve(): String = stringResource(id, *args.toTypedArray())

/** Resolve with an explicit context (for services, notifications, below Android 13). */
fun UiText.resolve(context: Context): String = context.getString(id, *args.toTypedArray())
