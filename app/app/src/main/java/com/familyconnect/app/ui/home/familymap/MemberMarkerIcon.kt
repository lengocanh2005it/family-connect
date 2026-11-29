package com.familyconnect.app.ui.home.familymap

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.DisplayMetrics
import com.familyconnect.app.R

internal const val SELECTED_SCALE = 1.2f
internal const val SELECT_ANIMATION_MS = 180
internal const val PIN_IMAGE = "family-pin"
internal const val PIN_IMAGE_ME = "family-pin-me"

internal const val PIN_CENTER_TO_TIP = (249f - 136f) / 4f
internal const val PIN_HOLE_TO_TIP = (249f - 104f) / 4f

internal fun firstLetter(name: String): String =
    name.trim().firstOrNull()?.uppercase() ?: "?"

internal fun pinImage(context: Context, isMe: Boolean): Bitmap =
    BitmapFactory.decodeResource(
        context.resources,
        if (isMe) R.drawable.img_map_pin_me else R.drawable.img_map_pin,
        BitmapFactory.Options().apply { inScaled = false },
    ).apply { density = DisplayMetrics.DENSITY_XXXHIGH }
