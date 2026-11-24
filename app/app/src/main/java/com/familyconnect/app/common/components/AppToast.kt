package com.familyconnect.app.common.components

import androidx.annotation.MainThread
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.CircleCheck
import com.composables.icons.lucide.CircleX
import com.composables.icons.lucide.Info
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.TriangleAlert
import com.familyconnect.app.common.theme.AppShapes
import com.familyconnect.app.common.theme.AppSpacing
import com.familyconnect.app.common.theme.AppToastColors
import com.familyconnect.app.core.ui.FamilyConnectTheme
import kotlinx.coroutines.delay
import kotlin.math.abs

enum class AppToastType { Neutral, Success, Error, Warning, Info, Loading }

enum class AppToastDuration(val milliseconds: Long) {
    Short(4_000), Long(8_000), Indefinite(kotlin.Long.MAX_VALUE),
}

class AppToastAction(val label: String, val onClick: () -> Unit) {
    init { require(label.isNotBlank()) { "Toast action label must not be blank" } }
}

class AppToastData internal constructor(
    val message: String,
    val type: AppToastType,
    val title: String?,
    val duration: AppToastDuration,
    val action: AppToastAction?,
)

@Stable
class AppToastState {
    var currentToast by mutableStateOf<AppToastData?>(null)
        private set

    @MainThread
    fun show(
        message: String,
        type: AppToastType = AppToastType.Info,
        title: String? = null,
        duration: AppToastDuration = if (type == AppToastType.Loading) {
            AppToastDuration.Indefinite
        } else AppToastDuration.Short,
        action: AppToastAction? = null,
    ) {
        require(message.isNotBlank()) { "Toast message must not be blank" }
        currentToast = AppToastData(message, type, title?.takeIf { it.isNotBlank() }, duration, action)
    }

    @MainThread
    fun dismiss(toast: AppToastData? = currentToast) {
        if (currentToast === toast) currentToast = null
    }
}

val LocalAppToastState = staticCompositionLocalOf<AppToastState> {
    error("AppToastContainer must wrap this content")
}

@Composable
fun rememberAppToastState(): AppToastState = remember { AppToastState() }

@Composable
fun AppToastContainer(
    modifier: Modifier = Modifier,
    state: AppToastState = rememberAppToastState(),
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalAppToastState provides state) {
        Box(modifier.fillMaxSize()) {
            content()
            AppToastHost(state, Modifier.align(Alignment.TopCenter))
        }
    }
}

@Composable
fun AppToastHost(state: AppToastState, modifier: Modifier = Modifier) {
    val toast = state.currentToast
    val accessibilityManager = LocalAccessibilityManager.current
    LaunchedEffect(toast, accessibilityManager) {
        if (toast != null && toast.duration != AppToastDuration.Indefinite) {
            val timeout = accessibilityManager?.calculateRecommendedTimeoutMillis(
                originalTimeoutMillis = toast.duration.milliseconds,
                containsIcons = true,
                containsText = true,
                containsControls = toast.action != null,
            ) ?: toast.duration.milliseconds
            delay(timeout)
            state.dismiss(toast)
        }
    }
    AnimatedContent(
        targetState = toast,
        modifier = modifier
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(AppSpacing.regular),
        transitionSpec = {
            (slideInVertically { -it } + fadeIn()) togetherWith
                (slideOutVertically { -it } + fadeOut())
        },
        contentAlignment = Alignment.TopCenter,
        label = "topToast",
    ) { visibleToast ->
        if (visibleToast != null) {
            AppToast(visibleToast, onDismiss = { state.dismiss(visibleToast) })
        }
    }
}

@Composable
private fun AppToast(toast: AppToastData, onDismiss: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val dismissToast by rememberUpdatedState(onDismiss)
    var dragOffset by remember(toast) { mutableStateOf(0f) }
    var isDragging by remember(toast) { mutableStateOf(false) }
    val dismissThreshold = with(LocalDensity.current) { 32.dp.toPx() }
    val offset by animateFloatAsState(
        targetValue = dragOffset,
        animationSpec = if (isDragging) snap() else spring(),
        label = "toastDragOffset",
    )
    val accent = when (toast.type) {
        AppToastType.Neutral, AppToastType.Loading -> colors.onSurface
        AppToastType.Success -> AppToastColors.success
        AppToastType.Error -> colors.error
        AppToastType.Warning -> AppToastColors.warning
        AppToastType.Info -> AppToastColors.info
    }
    val containerColor = when (toast.type) {
        AppToastType.Neutral, AppToastType.Loading -> colors.surfaceContainerHigh
        AppToastType.Success -> AppToastColors.successContainer
        AppToastType.Error -> colors.errorContainer
        AppToastType.Warning -> AppToastColors.warningContainer
        AppToastType.Info -> AppToastColors.infoContainer
    }
    Surface(
        modifier = Modifier
            .widthIn(max = 560.dp)
            .fillMaxWidth()
            .graphicsLayer {
                translationX = offset
            }
            .pointerInput(toast, dismissThreshold) {
                detectHorizontalDragGestures(
                    onDragStart = { isDragging = true },
                    onHorizontalDrag = { change, amount ->
                        change.consume()
                        dragOffset += amount
                    },
                    onDragEnd = {
                        isDragging = false
                        if (abs(dragOffset) >= dismissThreshold) {
                            dismissToast()
                        } else {
                            dragOffset = 0f
                        }
                    },
                    onDragCancel = {
                        isDragging = false
                        dragOffset = 0f
                    },
                )
            }
            .semantics {
                liveRegion = if (toast.type == AppToastType.Error) LiveRegionMode.Assertive else LiveRegionMode.Polite
                dismiss { dismissToast(); true }
            },
        shape = AppShapes.small,
        color = containerColor,
        contentColor = accent,
        shadowElevation = 0.dp,
        tonalElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = AppSpacing.regular,
                vertical = AppSpacing.medium,
            ),
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.medium),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (toast.type == AppToastType.Loading) {
                CircularProgressIndicator(Modifier.size(22.dp), color = accent, strokeWidth = 2.dp)
            } else {
                Icon(
                    imageVector = when (toast.type) {
                        AppToastType.Success -> Lucide.CircleCheck
                        AppToastType.Error -> Lucide.CircleX
                        AppToastType.Warning -> Lucide.TriangleAlert
                        else -> Lucide.Info
                    },
                    contentDescription = when (toast.type) {
                        AppToastType.Success -> "Success"
                        AppToastType.Error -> "Error"
                        AppToastType.Warning -> "Warning"
                        AppToastType.Info -> "Information"
                        else -> null
                    },
                    tint = accent,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AppSpacing.tiny)) {
                toast.title?.let {
                    Text(it, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                }
                Text(toast.message, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                toast.action?.let { action ->
                    AppButton(
                        text = action.label,
                        onClick = {
                            onDismiss()
                            action.onClick()
                        },
                        modifier = Modifier,
                        style = AppButtonStyle.TextOnly,
                        size = AppButtonSize.Small,
                    )
                }
            }
        }
    }
}

