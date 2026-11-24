package com.familyconnect.app.moments.feed

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.*
import com.familyconnect.app.common.components.AppActionCard
import com.familyconnect.app.common.components.AppAvatar
import com.familyconnect.app.common.components.AppButton
import com.familyconnect.app.common.components.AppIconButton
import com.familyconnect.app.common.components.AppScreenLayout
import com.familyconnect.app.common.theme.AppShapes
import com.familyconnect.app.common.theme.AppSpacing
import com.familyconnect.app.model.AppButtonStyle
import com.familyconnect.app.moments.feed.components.MomentArtwork

@Composable
internal fun FeedScreen(vm: FeedViewModel, onBack: () -> Unit, onCamera: () -> Unit, onPlace: (String) -> Unit) {
    AppScreenLayout("Bản tin", onBack, actions = {
        AppIconButton(onClick = onCamera) { Icon(Lucide.Camera, "Đăng bài viết") }
    }) {
        item {
            Text("Chuyện quanh bạn.", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text("Lorem ipsum dolor sit amet, consectetur adipiscing elit.", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall)
        }
        item { AppActionCard(Lucide.Camera, "Hôm nay có gì vui?", "Lorem ipsum dolor sit amet, consectetur adipiscing elit.") { onCamera() } }
        if (vm.visibleMoments.isEmpty()) item {
            Surface(shape = AppShapes.card, color = MaterialTheme.colorScheme.primaryContainer) {
                Column(Modifier.fillMaxWidth().padding(AppSpacing.large), verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
                    Text("Bắt đầu câu chuyện của nhóm", style = MaterialTheme.typography.titleMedium)
                    Text("Lorem ipsum dolor sit amet, consectetur adipiscing elit.")
                }
            }
        }
        items(vm.visibleMoments, key = { it.id }) { moment ->
            Card(shape = AppShapes.card, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest)) {
                Column(Modifier.padding(AppSpacing.regular), verticalArrangement = Arrangement.spacedBy(AppSpacing.medium)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AppAvatar(moment.author)
                        Column(Modifier.padding(start = 10.dp)) {
                            Text(moment.author, fontWeight = FontWeight.Bold)
                            Text("${moment.audience} · Lorem ipsum.", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    if (moment.photo != null) Image(moment.photo.asImageBitmap(), "Ảnh vừa chụp của ${moment.author}", Modifier.fillMaxWidth().height(240.dp).clip(AppShapes.small), contentScale = ContentScale.Crop)
                    else MomentArtwork(moment)
                    if (moment.caption.isNotBlank()) Text(moment.caption, style = MaterialTheme.typography.bodyLarge)
                    moment.place?.let { place ->
                        AppButton(text = place, onClick = { onPlace(place) }, style = AppButtonStyle.Outlined, leadingIcon = { Icon(Lucide.MapPin, null) })
                    }
                    HorizontalDivider()
                    Row {
                        AppButton(
                            text = if (moment.liked) "Đã thích" else "Thích",
                            onClick = {},
                            enabled = false,
                            style = AppButtonStyle.Text,
                            leadingIcon = { Icon(Lucide.Heart, null, tint = if (moment.liked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface) },
                        )
                        AppButton(
                            text = "Bình luận (${moment.comments.size})",
                            onClick = {},
                            enabled = false,
                            style = AppButtonStyle.Text,
                            leadingIcon = { Icon(Lucide.MessageCircle, null) },
                        )
                    }
                }
            }
        }
    }
}
