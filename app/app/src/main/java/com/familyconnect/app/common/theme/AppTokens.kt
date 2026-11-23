package com.familyconnect.app.common.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color

object AppSpacing {
    val tiny = 4.dp
    val small = 8.dp
    val medium = 12.dp
    val regular = 16.dp
    val large = 24.dp
    val extraLarge = 32.dp
    val screen = 24.dp
}

object AppShapes {
    val small = RoundedCornerShape(12.dp)
    val card = RoundedCornerShape(24.dp)
    val pill = RoundedCornerShape(50)
}

object AppToastColors {
    val success = Color(0xFF287344)
    val successContainer = Color(0xFFE2F2E7)
    val warning = Color(0xFF8A5B12)
    val warningContainer = Color(0xFFFFF0CC)
    val info = Color(0xFF2C63A0)
    val infoContainer = Color(0xFFE4EEFA)
}
