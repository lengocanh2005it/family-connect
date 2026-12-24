package com.familyconnect.app.ui.common.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MapPin
import com.familyconnect.app.api.chat.LocationSnapshotDto
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.formatting.accuracyLabel
import com.familyconnect.app.ui.common.formatting.toDisplayDateTime
import com.familyconnect.app.ui.common.model.resolve
import com.familyconnect.app.ui.common.theme.AppSpacing
import java.time.Instant

/** One captured location: where ([placeName], once known), when and how precisely. Follows the content color of its container. */
@Composable
internal fun LocationSnapshotRow(
    location: LocationSnapshotDto,
    placeName: String?,
    modifier: Modifier = Modifier,
    opensMap: Boolean = false,
) {
    val color = LocalContentColor.current
    val dateTime = Instant.parse(location.capturedAt)
        .toDisplayDateTime(locale = LocalConfiguration.current.locales[0])
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.medium),
    ) {
        AppIconBadge(Lucide.MapPin, size = 36.dp, highlighted = true)
        Column(Modifier.weight(1f)) {
            Text(
                placeName ?: stringResource(R.string.chat_shared_location),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "$dateTime\n${location.accuracyLabel().resolve()}",
                style = MaterialTheme.typography.bodySmall,
                color = color.copy(alpha = 0.72f),
            )
        }
        if (opensMap) Icon(Lucide.ChevronRight, contentDescription = null, modifier = Modifier.size(16.dp), tint = color.copy(alpha = 0.72f))
    }
}
