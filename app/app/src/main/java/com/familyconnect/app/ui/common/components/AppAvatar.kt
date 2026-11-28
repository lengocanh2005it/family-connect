package com.familyconnect.app.ui.common.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.familyconnect.app.ui.common.theme.AppShapes

@Composable
fun AppAvatar(text: String, modifier: Modifier = Modifier.size(44.dp)) {
    Box(
        modifier.clip(AppShapes.small).background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text.split(" ").filter { it.isNotEmpty() }.takeLast(2).joinToString("") { it.take(1) },
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            style = MaterialTheme.typography.titleSmall,
        )
    }
}

