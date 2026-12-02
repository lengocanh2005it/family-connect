package com.familyconnect.app.ui.moments.feed

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.composables.icons.lucide.*
import com.familyconnect.app.model.MomentPlace
import com.familyconnect.app.ui.common.components.AppHeader
import com.familyconnect.app.ui.common.components.AppIconButton
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.ui.moments.feed.components.MomentCard

@Composable
internal fun FeedScreen(vm: FeedViewModel, onBack: () -> Unit, onCamera: () -> Unit, onOpenMoment: (String) -> Unit, onPlace: (MomentPlace) -> Unit) {
    val moments by vm.moments.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()) {
        AppHeader("Feed", onBack, actions = {
            AppIconButton(onClick = onCamera) { Icon(Lucide.Camera, "Create post") }
        })
        LazyColumn(Modifier.fillMaxSize().testTag("page-list"), contentPadding = PaddingValues(bottom = AppSpacing.large)) {
            if (moments.isEmpty()) item {
                Surface(Modifier.padding(AppSpacing.regular), shape = AppShapes.card, color = MaterialTheme.colorScheme.primaryContainer) {
                    Column(Modifier.fillMaxWidth().padding(AppSpacing.large), verticalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
                        Text("Start your group’s story", style = MaterialTheme.typography.titleMedium)
                        Text("Lorem ipsum dolor sit amet, consectetur adipiscing elit.")
                    }
                }
            }
            items(moments, key = { it.id }) { moment ->
                MomentCard(
                    moment = moment,
                    onLike = { vm.toggleLike(moment.id) },
                    onComments = { onOpenMoment(moment.id) },
                    onPlace = onPlace,
                    modifier = Modifier.padding(bottom = AppSpacing.medium),
                )
            }
        }
    }
}
