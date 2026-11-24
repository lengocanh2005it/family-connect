package com.familyconnect.app.home.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

@Composable
internal fun MapIllustration() {
    Canvas(Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        // Stylized geography, intentionally separate from real location data.
        drawRoundRect(Color(0xFFDDEBD6), topLeft = Offset(w * .02f, h * .25f), size = androidx.compose.ui.geometry.Size(w * .47f, h * .3f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(48.dp.toPx()))
        drawRoundRect(Color(0xFFDDEBD6), topLeft = Offset(w * .48f, h * .68f), size = androidx.compose.ui.geometry.Size(w * .55f, h * .25f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(56.dp.toPx()))
        val river = Path().apply {
            moveTo(w * 1.05f, h * .1f)
            cubicTo(w * .65f, h * .35f, w * 1.02f, h * .65f, w * .58f, h)
        }
        drawPath(river, Color(0xFFCCE5ED), style = Stroke(60.dp.toPx()))
        for (row in 0..9) {
            for (col in 0..5) {
                if ((row + col) % 4 != 0) drawRoundRect(
                    color = Color(0xFFE4E5DF), topLeft = Offset(w * col * .2f + 8.dp.toPx(), h * row * .12f),
                    size = androidx.compose.ui.geometry.Size(w * .12f, h * .055f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(6.dp.toPx()),
                )
            }
        }
        for (i in 0..7) {
            val road = Path().apply {
                moveTo(-w * .2f, h * i * .17f)
                cubicTo(w * .25f, h * (i * .17f - .04f), w * .6f, h * (i * .17f + .1f), w * 1.2f, h * (i * .17f + .04f))
            }
            drawPath(road, Color(0xFFE1E4DE), style = Stroke(17.dp.toPx()))
            drawPath(road, Color.White, style = Stroke(13.dp.toPx()))
        }
        for (i in 0..4) {
            drawLine(Color.White, Offset(w * i * .32f, 0f), Offset(w * (i * .32f - .32f), h), 12.dp.toPx())
        }
        val avenue = Path().apply { moveTo(-w * .1f, h * .7f); cubicTo(w * .35f, h * .58f, w * .6f, h * .24f, w * 1.1f, h * .24f) }
        drawPath(avenue, Color(0xFFE8DCC6), style = Stroke(24.dp.toPx()))
        drawPath(avenue, Color(0xFFFFFCF4), style = Stroke(18.dp.toPx()))
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        Text("LOREM IPSUM", Modifier.offset(x = maxWidth * .12f, y = maxHeight * .26f), style = MaterialTheme.typography.labelSmall, color = Color(0xFF8BA184))
        Text("LOREM IPSUM", Modifier.offset(x = maxWidth * .57f, y = maxHeight * .28f), style = MaterialTheme.typography.labelSmall, color = Color(0xFFA0A6A2))
    }
}
