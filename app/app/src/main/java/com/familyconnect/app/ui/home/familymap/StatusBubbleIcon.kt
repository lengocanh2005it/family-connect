package com.familyconnect.app.ui.home.familymap

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.util.TypedValue
import kotlin.math.ceil
import kotlin.math.max

internal const val BUBBLE_MARGIN_DP = 6f
private const val TEXT_SP = 12f
private const val PAD_H_DP = 9f
private const val PAD_V_DP = 5f
private const val GAP_DP = 4f
private const val MAX_TEXT_DP = 128f
private const val TAIL_HEIGHT_DP = 7f
private const val TAIL_START_DP = 9f
private const val TAIL_WIDTH_DP = 9f
private const val SHADOW_RADIUS_DP = 3f
private const val SHADOW_DY_DP = 1f
private const val BORDER_DP = 0.75f
private val BUBBLE_FILL = Color.WHITE
private val BUBBLE_TEXT = Color.rgb(38, 38, 38)
private val BUBBLE_BORDER = Color.argb(26, 0, 0, 0)
private val BUBBLE_SHADOW = Color.argb(46, 0, 0, 0)

internal fun statusBubbleId(emoji: String, text: String, fontScale: Float): String =
    "status-bubble-" + "$emoji\u0000$text\u0000$fontScale".hashCode()

internal fun statusBubbleImage(context: Context, emoji: String, text: String): Bitmap {
    val metrics = context.resources.displayMetrics
    fun dp(value: Float) = value * metrics.density
    val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, TEXT_SP, metrics)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        color = BUBBLE_TEXT
    }
    val emojiPaint = TextPaint(textPaint).apply { typeface = Typeface.DEFAULT }
    val label = TextUtils.ellipsize(text, textPaint, dp(MAX_TEXT_DP), TextUtils.TruncateAt.END).toString()
    val emojiWidth = emojiPaint.measureText(emoji)
    val textWidth = textPaint.measureText(label)
    val metricsText = textPaint.fontMetrics
    val lineHeight = max(metricsText.descent - metricsText.ascent, emojiPaint.fontMetrics.let { it.descent - it.ascent })

    val margin = dp(BUBBLE_MARGIN_DP)
    val bubbleWidth = dp(PAD_H_DP) * 2 + emojiWidth + dp(GAP_DP) + textWidth
    val bubbleHeight = dp(PAD_V_DP) * 2 + lineHeight
    val tailHeight = dp(TAIL_HEIGHT_DP)
    val width = ceil(margin * 2 + bubbleWidth).toInt()
    val height = ceil(margin * 2 + bubbleHeight + tailHeight).toInt()

    val body = RectF(margin, margin, margin + bubbleWidth, margin + bubbleHeight)
    val radius = bubbleHeight / 2f
    val tailStart = margin + dp(TAIL_START_DP)
    val tailEnd = tailStart + dp(TAIL_WIDTH_DP)
    val tip = margin + bubbleHeight + tailHeight
    val shape = Path().apply {
        addRoundRect(body, radius, radius, Path.Direction.CW)
        val tail = Path().apply {
            moveTo(tailStart, body.bottom - 1f)
            quadTo(tailStart, tip - tailHeight * 0.3f, margin, tip)
            quadTo(tailStart + (tailEnd - tailStart) * 0.6f, tip - tailHeight * 0.35f, tailEnd, body.bottom - 1f)
            close()
        }
        op(tail, Path.Op.UNION)
    }

    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    bitmap.density = metrics.densityDpi
    val canvas = Canvas(bitmap)
    canvas.drawPath(shape, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = BUBBLE_FILL
        setShadowLayer(dp(SHADOW_RADIUS_DP), 0f, dp(SHADOW_DY_DP), BUBBLE_SHADOW)
    })
    canvas.drawPath(shape, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(BORDER_DP)
        color = BUBBLE_BORDER
    })
    val baseline = body.centerY() - (metricsText.ascent + metricsText.descent) / 2f
    var x = body.left + dp(PAD_H_DP)
    canvas.drawText(emoji, x, baseline, emojiPaint)
    x += emojiWidth + dp(GAP_DP)
    canvas.drawText(label, x, baseline, textPaint)
    return bitmap
}
