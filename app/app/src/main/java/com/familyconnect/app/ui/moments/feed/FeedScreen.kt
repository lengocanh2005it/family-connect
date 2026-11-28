package com.familyconnect.app.ui.moments.feed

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
import com.familyconnect.app.ui.common.components.AppActionCard
import com.familyconnect.app.ui.common.components.AppAvatar
import com.familyconnect.app.ui.common.components.AppButton
import com.familyconnect.app.ui.common.components.AppIconButton
import com.familyconnect.app.ui.common.components.AppScreenLayout
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.common.model.AppButtonStyle
import com.familyconnect.app.ui.moments.feed.components.MomentArtwork

@Composable
internal fun FeedScreen(vm: FeedViewModel, onBack: () -> Unit, onCamera: () -> Unit, onPlace: (String) -> Unit) {
    AppScreenLayout("Feed", onBack, actions = {
        AppIconButton(onClick = onCamera) { Icon(Lucide.Camera, "Create post") }
    }) {
        item {
            Text("Stories around you.", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text("Lorem ipsum dolor sit amet, consectetur adipiscing elit.", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall)
        }
        item { AppActionCard(Lucide.Camera, "What made you smile today?", "Lorem ipsum dolor sit amet, consectetur adipiscing elit.") { onCamera() } }
        if (vm.visibleMoments.isEmpty()) item {
            Surface(shape = AppShapes.card, color = MaterialTheme.colorScheme.primaryContainer) {
                Column(Modifier.fillMaxWidth().padding(AppSpacing.large), verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
                    Text("Start your group’s story", style = MaterialTheme.typography.titleMedium)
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
                    if (moment.photo != null) Image(moment.photo.asImageBitmap(), "Photo captured by ${moment.author}", Modifier.fillMaxWidth().height(240.dp).clip(AppShapes.small), contentScale = ContentScale.Crop)
                    else MomentArtwork(moment)
                    if (moment.caption.isNotBlank()) Text(moment.caption, style = MaterialTheme.typography.bodyLarge)
                    moment.place?.let { place ->
                        AppButton(text = place, onClick = { onPlace(place) }, style = AppButtonStyle.Outlined, leadingIcon = { Icon(Lucide.MapPin, null) })
                    }
                    HorizontalDivider()
                    Row {
                        AppButton(
                            text = if (moment.liked) "Liked" else "Like",
                            onClick = {},
                            enabled = false,
                            style = AppButtonStyle.Text,
                            leadingIcon = { Icon(Lucide.Heart, null, tint = if (moment.liked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface) },
                        )
                        AppButton(
                            text = "Comments (${moment.comments.size})",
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
