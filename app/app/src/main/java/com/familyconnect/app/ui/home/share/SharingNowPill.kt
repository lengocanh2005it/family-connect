package com.familyconnect.app.ui.home.share

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Users
import com.familyconnect.app.ui.common.theme.AppShapes
import com.familyconnect.app.ui.common.theme.AppSpacing
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal data class SharingAudience(
    val everyone: Boolean,
    val names: List<String>,
    val recipientCount: Int,
    val known: Boolean = true,
)

internal fun audienceLabel(audience: SharingAudience): String {
    val names = audience.names
    val count = audience.recipientCount
    return when {
        !audience.known -> "Sharing your location"
        audience.everyone -> "Your family can see you"
        names.isEmpty() -> if (count == 1) "1 person can see you" else "$count people can see you"
        count == 1 -> "${names[0]} can see you"
        count == 2 && names.size >= 2 -> "${names[0]} and ${names[1]} can see you"
        count == 3 && names.size >= 3 -> "${names[0]}, ${names[1]} and ${names[2]} can see you"
        names.size >= 2 -> "${names[0]}, ${names[1]} and ${count - 2} others can see you"
        else -> "${names[0]} and ${count - 1} others can see you"
    }
}

@Composable
internal fun SharingNowPill(
    audience: SharingAudience,
    expiresAt: Instant,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accuracyMeters: Int? = null,
    updatesHint: String = PILL_FOREGROUND_HINT,
) {
    val label = audienceLabel(audience)
    val until = expiresAt.atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("HH:mm"))
    val details = listOfNotNull("until $until", accuracyMeters?.let { "±$it m" }).joinToString(" · ")
    val accuracyDescription = accuracyMeters?.let { " Location accuracy: plus or minus $it meters." }.orEmpty()
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                contentDescription = "$label until $until.$accuracyDescription $updatesHint. Change who can see you."
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
        shape = AppShapes.small,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke((0.5).dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = AppSpacing.small, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LiveDot(size = 8.dp)
            AudienceMark(audience, Modifier.padding(start = 2.dp, end = 6.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    details,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    updatesHint,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                Lucide.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(start = 6.dp)
                    .size(24.dp),
            )
        }
    }
}

@Composable
private fun AudienceMark(audience: SharingAudience, modifier: Modifier = Modifier) {
    if (!audience.known) return
    if (audience.everyone || audience.names.isEmpty()) {
        Box(
            modifier = modifier
                .size(24.dp)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Lucide.Users, contentDescription = null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(13.dp))
        }
        return
    }
    val overflow = audience.recipientCount > MAX_FACES && audience.names.size >= 2
    val shown = if (overflow) audience.names.take(2) else audience.names.take(MAX_FACES)
    val marks = shown.map { it.trim().take(1).uppercase() } +
        listOfNotNull(if (overflow) "+${audience.recipientCount - shown.size}" else null)
    Box(modifier.size(width = (24 + (marks.size - 1) * FACE_STEP).dp, height = 24.dp)) {
        marks.forEachIndexed { index, mark ->
            val isCount = overflow && index == marks.lastIndex
            Box(
                modifier = Modifier
                    .offset(x = (index * FACE_STEP).dp)
                    .size(24.dp)
                    .border(2.dp, MaterialTheme.colorScheme.surfaceContainerLowest, CircleShape)
                    .padding(2.dp)
                    .background(
                        if (isCount) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.secondaryContainer,
                        CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    mark,
                    style = if (isCount) MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp) else MaterialTheme.typography.labelSmall,
                    color = if (isCount) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSecondaryContainer,
                    maxLines = 1,
                )
            }
        }
    }
}

private const val MAX_FACES = 3
private const val FACE_STEP = 13
