package com.familyconnect.app.home.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.familyconnect.app.common.components.AppAvatar
import com.familyconnect.app.common.theme.AppShapes
import com.familyconnect.app.common.theme.AppSpacing
import com.familyconnect.app.model.MapMember

@Composable
internal fun MapPin(member: MapMember, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(shape = AppShapes.small, color = MaterialTheme.colorScheme.surfaceContainerLowest, shadowElevation = 8.dp, border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceContainerLowest)) {
            Box(Modifier.padding(AppSpacing.tiny)) { AppAvatar(member.name, Modifier.size(46.dp)) }
        }
        Box(Modifier.size(width = 3.dp, height = 8.dp).background(MaterialTheme.colorScheme.surfaceContainerLowest))
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerLowest, shadowElevation = 2.dp) {
            Column(Modifier.padding(horizontal = 10.dp, vertical = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(member.name, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                Text(member.freshness, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
