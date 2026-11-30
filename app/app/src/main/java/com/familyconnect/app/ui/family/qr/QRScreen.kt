package com.familyconnect.app.ui.family.qr

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.*
import com.familyconnect.app.ui.common.components.AppScreenLayout
import com.familyconnect.app.ui.common.theme.AppShapes

@Composable
internal fun QRScreen(onBack: () -> Unit) {
    AppScreenLayout("Scan QR code", onBack) {
        item {
            Surface(Modifier.fillMaxWidth().height(260.dp), shape = AppShapes.card, color = MaterialTheme.colorScheme.primary) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Icon(Lucide.ScanLine, null, Modifier.size(100.dp))
                    Text("Place the QR code inside the frame", Modifier.padding(top = 20.dp))
                }
            }
        }
        item { Text("No connection code is available to scan yet.", style = MaterialTheme.typography.bodyMedium) }
    }
}
