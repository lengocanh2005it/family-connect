package com.familyconnect.app.ui.common.theme

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.em
import com.familyconnect.app.R

private val SFProFontFamily = FontFamily(
    Font(R.font.sf_pro_regular, FontWeight.Normal),
    Font(R.font.sf_pro_medium, FontWeight.Medium),
    Font(R.font.sf_pro_bold, FontWeight.SemiBold),
    Font(R.font.sf_pro_bold, FontWeight.Bold),
)
private const val LINE_HEIGHT_RATIO = 1.2f

private fun TextStyle.tight(): TextStyle = copy(
    lineHeight = LINE_HEIGHT_RATIO.em,
    lineHeightStyle = LineHeightStyle(
        alignment = LineHeightStyle.Alignment.Center,
        trim = LineHeightStyle.Trim.None,
    ),
)

private val SFProTypography = Typography().run {
    copy(
        displayLarge = displayLarge.copy(fontFamily = SFProFontFamily).tight(),
        displayMedium = displayMedium.copy(fontFamily = SFProFontFamily).tight(),
        displaySmall = displaySmall.copy(fontFamily = SFProFontFamily).tight(),
        headlineLarge = headlineLarge.copy(fontFamily = SFProFontFamily).tight(),
        headlineMedium = headlineMedium.copy(fontFamily = SFProFontFamily).tight(),
        headlineSmall = headlineSmall.copy(fontFamily = SFProFontFamily).tight(),
        titleLarge = titleLarge.copy(fontFamily = SFProFontFamily).tight(),
        titleMedium = titleMedium.copy(fontFamily = SFProFontFamily).tight(),
        titleSmall = titleSmall.copy(fontFamily = SFProFontFamily).tight(),
        bodyLarge = bodyLarge.copy(fontFamily = SFProFontFamily).tight(),
        bodyMedium = bodyMedium.copy(fontFamily = SFProFontFamily).tight(),
        bodySmall = bodySmall.copy(fontFamily = SFProFontFamily).tight(),
        labelLarge = labelLarge.copy(fontFamily = SFProFontFamily).tight(),
        labelMedium = labelMedium.copy(fontFamily = SFProFontFamily).tight(),
        labelSmall = labelSmall.copy(fontFamily = SFProFontFamily).tight(),
    )
}

private val LightColorScheme = lightColorScheme(
    background = Color(0xFFF7F7F5),
    onBackground = Color(0xFF262626),
    surface = Color(0xFFF7F7F5),
    onSurface = Color(0xFF262626),
    onSurfaceVariant = Color(0xFF666660),
    surfaceTint = Color(0xFF262626),
    primary = Color(0xFF262626),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE8E8E4),
    onPrimaryContainer = Color(0xFF262626),
    secondary = Color(0xFFF6CE60),
    onSecondary = Color(0xFF332B18),
    secondaryContainer = Color(0xFFF6CE60),
    onSecondaryContainer = Color(0xFF332B18),
    tertiary = Color(0xFF66553C),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF3E9D9),
    onTertiaryContainer = Color(0xFF66553C),
    surfaceVariant = Color(0xFFEEEEE9),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF3F3EF),
    surfaceContainer = Color(0xFFEEEEE9),
    surfaceContainerHigh = Color(0xFFE8E8E3),
    surfaceContainerHighest = Color(0xFFE2E2DD),
    outline = Color(0xFF777770),
    outlineVariant = Color(0xFFDDDDD5),
    error = Color(0xFFB3261E),
    onError = Color.White,
    errorContainer = Color(0xFFFCE7E4),
    onErrorContainer = Color(0xFF7D211B),
)

@Composable
fun FamilyConnectTheme(content: @Composable () -> Unit) {
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    MaterialTheme(
        colorScheme = LightColorScheme,
        typography = SFProTypography,
        shapes = Shapes(
            extraSmall = AppShapes.small,
            small = AppShapes.small,
            medium = AppShapes.small,
            large = AppShapes.card,
            extraLarge = AppShapes.card,
        ),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize().pointerInput(focusManager, keyboardController) {
                detectTapGestures(onTap = {
                    focusManager.clearFocus()
                    keyboardController?.hide()
                })
            },
            content = content,
        )
    }
}
