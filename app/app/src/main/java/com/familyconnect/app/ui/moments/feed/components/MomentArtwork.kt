package com.familyconnect.app.ui.moments.feed.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.*
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.model.Moment

@Composable
internal fun MomentArtwork(moment: Moment) {
    val isPark = moment.audienceId == "friends"
    Box(Modifier.fillMaxWidth().height(220.dp).clip(AppShapes.small)) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawRect(Brush.verticalGradient(if (isPark) listOf(Color(0xFFDDEEE9), Color(0xFFF4F3DC)) else listOf(Color(0xFFE7E0F5), Color(0xFFFFE8D5))))
            drawCircle(Color(0xFFFFF8DC), w * .11f, Offset(w * .76f, h * .27f))
            if (isPark) {
                val hills = Path().apply {
                    moveTo(0f, h * .7f); cubicTo(w * .25f, h * .3f, w * .6f, h, w, h * .45f)
                    lineTo(w, h); lineTo(0f, h); close()
                }
                drawPath(hills, Color(0xFF9EBBA1))
                val near = Path().apply {
                    moveTo(0f, h * .9f); cubicTo(w * .3f, h * .5f, w * .7f, h * .6f, w, h * .85f)
                    lineTo(w, h); lineTo(0f, h); close()
                }
                drawPath(near, Color(0xFF668D77))
                drawLine(Color(0xFF516B56), Offset(w * .23f, h * .4f), Offset(w * .23f, h * .87f), 5.dp.toPx())
                drawOval(Color(0xFF789C7A), Offset(w * .07f, h * .15f), Size(w * .32f, h * .5f))
            } else {
                drawRect(Color(0xFFCAA98F), Offset(0f, h * .69f), Size(w, h * .31f))
                drawRoundRect(Color(0xFFFAF4EA), Offset(w * .34f, h * .33f), Size(w * .26f, h * .42f), androidx.compose.ui.geometry.CornerRadius(18.dp.toPx()))
                drawCircle(Color(0xFFAF8164), w * .09f, Offset(w * .47f, h * .4f))
                drawLine(Color(0xFFB0B5CC), Offset(w * .1f, h * .76f), Offset(w * .78f, h * .76f), 12.dp.toPx())
            }
        }
        Surface(Modifier.align(Alignment.TopEnd).padding(AppSpacing.medium), shape = AppShapes.small, color = Color.White.copy(alpha = .8f)) {
            Text("SAMPLE PHOTO", Modifier.padding(horizontal = 9.dp, vertical = 5.dp), style = MaterialTheme.typography.labelSmall)
        }
        Text(if (isPark) "Lorem ipsum." else "Dolor sit amet.", Modifier.align(Alignment.BottomStart).padding(AppSpacing.regular), color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
    }
}
