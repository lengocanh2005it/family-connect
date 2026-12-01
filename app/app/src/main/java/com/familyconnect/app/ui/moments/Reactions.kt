package com.familyconnect.app.ui.moments

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.ReactionSummary
import com.familyconnect.app.dto.ReactionType
import com.familyconnect.app.repository.momentsrepository.MomentsRepository
import com.familyconnect.app.ui.common.theme.AppSpacing
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Optimistic reaction toggles (F14, W3-N8). A tap shows the new state at once; calls go out one at a
 * time in tap order, so the server ends on the last tap. Only the reply to the last tap is shown;
 * if that call fails the moment goes back to the last state the server confirmed.
 */
internal class ReactionSender(
    private val scope: CoroutineScope,
    private val repository: MomentsRepository,
    /** The summary shown now for a moment, or null when the moment is not shown. */
    private val read: (momentId: String) -> ReactionSummary?,
    private val write: (momentId: String, summary: ReactionSummary) -> Unit,
    private val onFailure: suspend (momentId: String, error: ApiError) -> Unit,
) {
    private val mutex = Mutex()
    private val latest = mutableMapOf<String, Int>()
    private val inFlight = mutableMapOf<String, Int>()
    private val confirmed = mutableMapOf<String, ReactionSummary>()

    fun toggle(momentId: String, type: ReactionType) {
        val shown = read(momentId) ?: return
        if ((inFlight[momentId] ?: 0) == 0) confirmed[momentId] = shown
        val wanted = shown.toggled(type)
        write(momentId, wanted)
        val seq = (latest[momentId] ?: 0) + 1
        latest[momentId] = seq
        inFlight[momentId] = (inFlight[momentId] ?: 0) + 1
        scope.launch {
            mutex.withLock {
                val mine = wanted.myReaction
                val result = if (mine == null) repository.removeReaction(momentId) else repository.setReaction(momentId, mine)
                inFlight[momentId] = (inFlight[momentId] ?: 1) - 1
                if (result is ApiResult.Success) confirmed[momentId] = result.value
                if (latest[momentId] != seq) return@withLock
                when (result) {
                    is ApiResult.Success -> write(momentId, result.value)
                    is ApiResult.Failure -> {
                        confirmed[momentId]?.let { write(momentId, it) }
                        onFailure(momentId, result.error)
                    }
                }
            }
        }
    }
}

internal val ReactionType.emoji: String
    get() = when (this) {
        ReactionType.LIKE -> "👍"
        ReactionType.LOVE -> "❤️"
        ReactionType.HAHA -> "😂"
        ReactionType.WOW -> "😮"
        ReactionType.SAD -> "😢"
    }

private val ReactionType.label: String
    get() = name.lowercase().replaceFirstChar { it.uppercase() }

/** One chip per reaction type with its count; my reaction is selected. Tapping it again removes it. */
@Composable
internal fun ReactionBar(summary: ReactionSummary, onReact: (ReactionType) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(AppSpacing.small)) {
        ReactionType.entries.forEach { type ->
            val count = summary.counts[type]
            val selected = summary.myReaction == type
            FilterChip(
                selected = selected,
                onClick = { onReact(type) },
                label = { Text(if (count > 0) "${type.emoji} $count" else type.emoji) },
                modifier = Modifier.semantics {
                    contentDescription = "${type.label}, $count" + if (selected) ", your reaction" else ""
                },
            )
        }
    }
}
