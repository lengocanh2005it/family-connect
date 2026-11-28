package com.familyconnect.app.ui.common.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.FamilyConnectTheme

@Composable
fun AppChoiceChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    FilterChip(
        selected = selected,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        label = { Text(text = text, style = MaterialTheme.typography.labelLarge) },
        shape = AppShapes.pill,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = colors.surfaceContainerLowest,
            labelColor = colors.onSurface,
            selectedContainerColor = colors.primary,
            selectedLabelColor = colors.onPrimary,
        ),
        border = null,
    )
}

@Preview(showBackground = true)
@Composable
private fun AppChoiceChipPreview() {
    FamilyConnectTheme {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AppChoiceChip(text = "Groups", selected = true, onClick = {})
            AppChoiceChip(text = "Direct", selected = false, onClick = {})
            AppChoiceChip(text = "Selected", selected = true, onClick = {}, enabled = false)
            AppChoiceChip(text = "Unavailable", selected = false, onClick = {}, enabled = false)
        }
    }
}
