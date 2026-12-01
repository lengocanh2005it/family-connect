package com.familyconnect.app.ui.family.connections

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.QrCode
import com.composables.icons.lucide.ScanLine
import com.composables.icons.lucide.Users
import com.familyconnect.app.ui.common.components.AppActionCard
import com.familyconnect.app.ui.common.components.AppScreenLayout

@Composable
internal fun ConnectionOptionsScreen(vm: ConnectionOptionsViewModel, onBack: () -> Unit, onCreateGroup: () -> Unit, onInvite: () -> Unit, onJoin: () -> Unit) {
    AppScreenLayout(vm.title, onBack) {
        item { Text(vm.description, style = MaterialTheme.typography.headlineSmall) }
        item { AppActionCard(Lucide.Users, "Create group", "Lorem ipsum dolor sit amet, consectetur adipiscing elit.", onCreateGroup) }
        item { AppActionCard(Lucide.QrCode, "Invite with QR", "Show a QR code and a one-time code that joins your family.", onInvite) }
        item { AppActionCard(Lucide.ScanLine, "Join a family", "Scan the owner's QR code or type their invite code.", onJoin) }
    }
}
