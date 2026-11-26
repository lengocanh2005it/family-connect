package com.familyconnect.app.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.*
import com.familyconnect.app.common.components.AppAvatar
import com.familyconnect.app.common.components.AppIconButton
import com.familyconnect.app.common.theme.AppShapes
import com.familyconnect.app.common.theme.AppSpacing
import com.familyconnect.app.home.components.MapIllustration
import com.familyconnect.app.home.components.MapPin
import com.familyconnect.app.model.AppButtonSize
import com.familyconnect.app.model.AppButtonStyle

@Composable
internal fun HomeScreen(
    vm: HomeViewModel,
    place: String?,
    onSettings: () -> Unit,
    onMessages: () -> Unit,
    onFeed: () -> Unit,
    onCamera: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant)) {
        val mapWidth = maxWidth
        val mapHeight = maxHeight
        MapIllustration()
        val positions = listOf(.16f to .34f, .65f to .43f, .22f to .58f, .66f to .56f)
        vm.visibleMembers.forEach { member ->
            val index = vm.mapMembers.indexOf(member)
            val (x, y) = positions[index % positions.size]
            MapPin(member, Modifier.offset(x = mapWidth * x, y = mapHeight * y))
        }
        if (place != null) {
            Surface(Modifier.align(Alignment.Center), shape = AppShapes.pill, color = MaterialTheme.colorScheme.surfaceContainerLowest) {
                Row(Modifier.padding(AppSpacing.medium), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
                    Icon(Lucide.MapPin, null)
                    Text(place, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(AppSpacing.regular)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpacing.medium)) {
                Surface(Modifier.weight(1f), shape = AppShapes.card, color = MaterialTheme.colorScheme.surfaceContainerLowest, shadowElevation = 8.dp) {
                    Row(Modifier.padding(AppSpacing.small), verticalAlignment = Alignment.CenterVertically) {
                        AppAvatar("Lorem ipsum 08", Modifier.size(44.dp))
                        Column(Modifier.padding(start = 12.dp, end = 8.dp)) {
                            Text("connect", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text("Lorem ipsum dolor sit amet.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                AppIconButton(onClick = onSettings, style = AppButtonStyle.Elevated) {
                    Icon(Lucide.Settings, "Cài đặt")
                }
            }
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(AppSpacing.medium)) {
                    AppIconButton(onClick = onFeed, style = AppButtonStyle.Elevated) { Icon(Lucide.Newspaper, "Bản tin", Modifier.size(22.dp)) }
                    AppIconButton(onClick = onMessages, style = AppButtonStyle.Elevated) { Icon(Lucide.MessageCircle, "Tin nhắn", Modifier.size(22.dp)) }
                    AppIconButton(onClick = onCamera, modifier = Modifier.size(64.dp), style = AppButtonStyle.Primary, size = AppButtonSize.Large) { Icon(Lucide.Camera, "Đăng bài viết", Modifier.size(28.dp)) }
                }
            }
        }
    }
}
