package com.familyconnect.app.ui.common.components

import android.graphics.Color.TRANSPARENT
import android.os.Build.VERSION.SDK_INT
import android.view.Window
import android.view.WindowManager.LayoutParams
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.rememberLottieComposition
import com.familyconnect.app.R

@Composable
fun AppLoadingOverlay(isLoading: Boolean) {
    if (!isLoading) return
    val loadingDescription = stringResource(R.string.common_loading)

    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect { window?.configureLoadingOverlay() }
        val composition by rememberLottieComposition(LottieCompositionSpec.RawRes(R.raw.lottie_loading))

        Box(
            modifier = Modifier
                .fillMaxSize()
                .semantics {
                    contentDescription = loadingDescription
                    progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
                }
                .background(Color.Black.copy(alpha = 0.2f)),
            contentAlignment = Alignment.Center,
        ) {
            LottieAnimation(
                composition = composition,
                iterations = LottieConstants.IterateForever,
                modifier = Modifier.size(200.dp),
            )
        }
    }
}

@Suppress("DEPRECATION")
private fun Window.configureLoadingOverlay() {
    setWindowAnimations(0)
    setLayout(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
    setDimAmount(0f)
    addFlags(LayoutParams.FLAG_LAYOUT_IN_SCREEN or LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
    statusBarColor = TRANSPARENT
    navigationBarColor = TRANSPARENT
    attributes = attributes.apply {
        if (SDK_INT >= 28) layoutInDisplayCutoutMode = if (SDK_INT >= 30) {
            LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        if (SDK_INT >= 30) setFitInsetsTypes(0)
    }
    if (SDK_INT >= 29) {
        isStatusBarContrastEnforced = false
        isNavigationBarContrastEnforced = false
    }
}
