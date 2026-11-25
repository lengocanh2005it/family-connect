package com.familyconnect.app.family.qr

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.*
import com.familyconnect.app.common.components.AppScreenLayout
import com.familyconnect.app.common.theme.AppShapes

@Composable
internal fun QRScreen(onBack: () -> Unit) {
    AppScreenLayout("Quét mã QR", onBack) {
        item {
            Surface(Modifier.fillMaxWidth().height(260.dp), shape = AppShapes.card, color = MaterialTheme.colorScheme.primary) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Icon(Lucide.ScanLine, null, Modifier.size(100.dp))
                    Text("Đưa mã QR vào trong khung", Modifier.padding(top = 20.dp))
                }
            }
        }
        item { Text("Chưa có mã kết nối để quét.", style = MaterialTheme.typography.bodyMedium) }
    }
}
