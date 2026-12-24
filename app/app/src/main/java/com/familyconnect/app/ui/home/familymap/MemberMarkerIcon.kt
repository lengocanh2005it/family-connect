package com.familyconnect.app.ui.home.familymap

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.util.DisplayMetrics
import com.familyconnect.app.R

internal const val SELECTED_SCALE = 1.2f
internal const val SELECT_ANIMATION_MS = 180
internal const val PIN_IMAGE = "family-pin"
internal const val PIN_IMAGE_ME = "family-pin-me"

internal const val PIN_CENTER_TO_TIP = (249f - 136f) / 4f
internal const val PIN_HOLE_TO_TIP = (249f - 104f) / 4f

/** The white hole of the pin images, in their pixels. The photo leaves a thin white ring. */
private const val PIN_HOLE_CENTER = 104f
private const val PIN_PHOTO_RADIUS = 71f

internal fun firstLetter(name: String): String =
    name.trim().firstOrNull()?.uppercase() ?: "?"

internal fun pinImage(context: Context, isMe: Boolean): Bitmap =
    BitmapFactory.decodeResource(
        context.resources,
        if (isMe) R.drawable.img_map_pin_me else R.drawable.img_map_pin,
        BitmapFactory.Options().apply { inScaled = false },
    ).apply { density = DisplayMetrics.DENSITY_XXXHIGH }

/** The pin with [photo], a square picture, in its hole. */
internal fun photoPinImage(context: Context, isMe: Boolean, photo: Bitmap): Bitmap {
    val pin = pinImage(context, isMe).copy(Bitmap.Config.ARGB_8888, true)
    val scale = PIN_PHOTO_RADIUS * 2 / photo.width
    val offset = PIN_HOLE_CENTER - PIN_PHOTO_RADIUS
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        shader = BitmapShader(photo, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(Matrix().apply { setScale(scale, scale); postTranslate(offset, offset) })
        }
    }
    Canvas(pin).drawCircle(PIN_HOLE_CENTER, PIN_HOLE_CENTER, PIN_PHOTO_RADIUS, paint)
    return pin.apply { density = DisplayMetrics.DENSITY_XXXHIGH }
}
