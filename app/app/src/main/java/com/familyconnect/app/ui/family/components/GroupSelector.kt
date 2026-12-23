package com.familyconnect.app.ui.family.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.components.AppChoiceChip
import com.familyconnect.app.ui.common.theme.AppSpacing
import com.familyconnect.app.model.Conversation

@Composable
internal fun GroupSelector(groups: List<Conversation>, selectedGroupId: String?, onSelect: (String?) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
        item(key = "all") { GroupChip(stringResource(R.string.family_group_all), selectedGroupId == null) { onSelect(null) } }
        items(groups, key = { it.familyId }) { group ->
            GroupChip(group.name, selectedGroupId == group.familyId) { onSelect(group.familyId) }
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
