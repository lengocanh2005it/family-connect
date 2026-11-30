package com.familyconnect.app.ui.moments.capture.components

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.*
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing

@Composable
internal fun CapturePreview(photo: Bitmap?) {
    Box(Modifier.fillMaxWidth().height(300.dp).background(MaterialTheme.colorScheme.primary, AppShapes.card), contentAlignment = Alignment.Center) {
        if (photo != null) Image(photo.asImageBitmap(), "Photo preview", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        else Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(AppSpacing.regular)) {
            Icon(Lucide.Camera, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.onPrimary)
            Text("Capture the moment", color = MaterialTheme.colorScheme.onPrimary)
            Text("Take a photo or choose one from your library", color = MaterialTheme.colorScheme.onPrimary.copy(alpha = .7f), style = MaterialTheme.typography.bodySmall)
        }
    }
}
