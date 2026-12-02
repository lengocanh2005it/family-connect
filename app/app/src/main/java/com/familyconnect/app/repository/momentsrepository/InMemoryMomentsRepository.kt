package com.familyconnect.app.repository.momentsrepository

import com.familyconnect.app.model.Moment
import com.familyconnect.app.model.MomentComment
import com.familyconnect.app.model.MomentPlace
import com.familyconnect.app.model.ReactionSummary
import com.familyconnect.app.model.ReactionType
import java.time.Duration
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

@Singleton
internal class InMemoryMomentsRepository @Inject constructor() : MomentsRepository {
    private val _moments = MutableStateFlow(sampleMoments(Instant.now()))
    override val moments: StateFlow<List<Moment>> = _moments.asStateFlow()

    override fun toggleLike(momentId: String) = updateMoment(momentId) { moment ->
        val mine = moment.reactions.myReaction
        val counts = moment.reactions.counts.toMutableMap()
        if (mine == null) {
            counts[ReactionType.LIKE] = (counts[ReactionType.LIKE] ?: 0) + 1
            moment.copy(reactions = ReactionSummary(counts, ReactionType.LIKE))
        } else {
            counts[mine] = ((counts[mine] ?: 0) - 1).coerceAtLeast(0)
            moment.copy(reactions = ReactionSummary(counts, null))
        }
    }

    override fun addComment(momentId: String, text: String) {
        val body = text.trim()
        if (body.isEmpty()) return
        updateMoment(momentId) { it.copy(comments = it.comments + MomentComment(text = body)) }
    }

    private fun updateMoment(momentId: String, change: (Moment) -> Moment) {
        _moments.update { list -> list.map { if (it.id == momentId) change(it) else it } }
    }
}

private const val FAMILY_ID = "00000000-0000-0000-0000-000000000001"

private fun counts(like: Int = 0, love: Int = 0, haha: Int = 0) =
    ReactionType.entries.associateWith { 0 } + mapOf(ReactionType.LIKE to like, ReactionType.LOVE to love, ReactionType.HAHA to haha)

private fun sampleMoments(now: Instant): List<Moment> = listOf(
    Moment(
        id = "moment-1",
        familyId = FAMILY_ID,
        authorId = "user-2",
        authorName = "Lorem Ipsum",
        caption = "Lorem ipsum dolor sit amet ✨",
        place = MomentPlace("Hồ Xuân Hương, Đà Lạt", 11.9416, 108.4419),
        mediaIds = listOf("media-1"),
        momentAt = now.minus(Duration.ofHours(5)),
        createdAt = now.minus(Duration.ofHours(5)),
        updatedAt = now.minus(Duration.ofHours(5)),
        reactions = ReactionSummary(counts(like = 6, love = 3)),
        comments = listOf(
            MomentComment(id = "comment-1", text = "Lorem ipsum dolor sit amet.", authorName = "Dolor Sit", createdAt = now.minus(Duration.ofHours(4))),
            MomentComment(id = "comment-2", text = "Consectetur adipiscing elit.", authorName = "Lorem Ipsum", createdAt = now.minus(Duration.ofHours(3))),
        ),
    ),
    Moment(
        id = "moment-2",
        familyId = FAMILY_ID,
        authorId = "user-3",
        authorName = "Dolor Sit",
        caption = "Ut enim ad minim veniam, quis nostrud exercitation ullamco laboris.",
        place = null,
        mediaIds = listOf("media-2"),
        momentAt = now.minus(Duration.ofDays(1)),
        createdAt = now.minus(Duration.ofDays(1)),
        updatedAt = now.minus(Duration.ofDays(1)),
        reactions = ReactionSummary(counts(like = 2, haha = 1), myReaction = ReactionType.LIKE),
    ),
    Moment(
        id = "moment-3",
        familyId = FAMILY_ID,
        authorId = "user-4",
        authorName = "Amet Consectetur",
        caption = null,
        place = MomentPlace("Hồ Gươm, Hoàn Kiếm, Hà Nội", 21.0287, 105.8524),
        mediaIds = listOf("media-3"),
        momentAt = now.minus(Duration.ofMinutes(12)),
        createdAt = now.minus(Duration.ofMinutes(12)),
        updatedAt = now.minus(Duration.ofMinutes(12)),
        reactions = ReactionSummary(),
    ),
).sortedByDescending { it.createdAt }
