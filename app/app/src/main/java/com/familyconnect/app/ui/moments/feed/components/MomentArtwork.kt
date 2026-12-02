package com.familyconnect.app.ui.moments.feed.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.dp

private fun artworkVariant(seed: String) = Math.floorMod(seed.hashCode(), 2)

internal fun artworkAspectRatio(seed: String): Float = if (artworkVariant(seed) == 0) 4f / 5f else 4f / 3f

@Composable
internal fun MomentArtwork(seed: String, modifier: Modifier = Modifier) {
    val variant = artworkVariant(seed)
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        if (variant == 0) {
            drawRect(Brush.verticalGradient(listOf(Color(0xFFB46DD6), Color(0xFFF06A8A), Color(0xFFFFA24C))))
            drawCircle(Color(0xFFFFE3A3), w * .12f, Offset(w * .72f, h * .62f))
            val hills = Path().apply {
                moveTo(0f, h * .72f); cubicTo(w * .25f, h * .55f, w * .6f, h * .9f, w, h * .66f)
                lineTo(w, h); lineTo(0f, h); close()
            }
            drawPath(hills, Color(0xFF5B2E5E))
            val near = Path().apply {
                moveTo(0f, h * .88f); cubicTo(w * .3f, h * .72f, w * .7f, h * .8f, w, h * .86f)
                lineTo(w, h); lineTo(0f, h); close()
            }
            drawPath(near, Color(0xFF2E1A3B))
        } else {
            drawRect(Brush.verticalGradient(listOf(Color(0xFFE7E0F5), Color(0xFFFFE8D5))))
            drawCircle(Color(0xFFFFF8DC), w * .11f, Offset(w * .76f, h * .27f))
            drawRect(Color(0xFFCAA98F), Offset(0f, h * .69f), Size(w, h * .31f))
            drawRoundRect(Color(0xFFFAF4EA), Offset(w * .34f, h * .33f), Size(w * .26f, h * .42f), CornerRadius(18.dp.toPx()))
            drawCircle(Color(0xFFAF8164), w * .09f, Offset(w * .47f, h * .4f))
            drawLine(Color(0xFFB0B5CC), Offset(w * .1f, h * .76f), Offset(w * .78f, h * .76f), 12.dp.toPx())
        }
    }
}
