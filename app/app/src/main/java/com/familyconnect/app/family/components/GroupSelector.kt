package com.familyconnect.app.family.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import com.familyconnect.app.common.components.AppChoiceChip
import com.familyconnect.app.common.theme.AppSpacing
import com.familyconnect.app.model.Conversation

@Composable
internal fun GroupSelector(groups: List<Conversation>, selectedGroupId: String?, onSelect: (String?) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
        item(key = "all") { GroupChip("Tất cả", selectedGroupId == null) { onSelect(null) } }
        items(groups, key = { it.id }) { group ->
            GroupChip(group.name, selectedGroupId == group.id) { onSelect(group.id) }
        }
    }
}

@Composable
private fun GroupChip(name: String, selected: Boolean, onClick: () -> Unit) {
    AppChoiceChip(
        text = name,
        selected = selected,
        onClick = onClick,
    )
}
