package com.familyconnect.app.ui.family.connections

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.composables.icons.lucide.KeyRound
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.QrCode
import com.composables.icons.lucide.Users
import com.familyconnect.app.ui.common.components.AppActionCard
import com.familyconnect.app.ui.common.components.AppScreenLayout

@Composable
internal fun ConnectionOptionsScreen(vm: ConnectionOptionsViewModel, onBack: () -> Unit, onCreateGroup: () -> Unit, onScanQR: () -> Unit, onJoinWithCode: () -> Unit) {
    AppScreenLayout(vm.title, onBack) {
        item { Text(vm.description, style = MaterialTheme.typography.headlineSmall) }
        item { AppActionCard(Lucide.Users, "Create group", "Lorem ipsum dolor sit amet, consectetur adipiscing elit.", onCreateGroup) }
        item { AppActionCard(Lucide.QrCode, "Connect via QR", "Lorem ipsum dolor sit amet, consectetur adipiscing elit.", onScanQR) }
        item { AppActionCard(Lucide.KeyRound, "Join with a code", "Type the invite code the family owner shares with you.", onJoinWithCode) }
    }
}
