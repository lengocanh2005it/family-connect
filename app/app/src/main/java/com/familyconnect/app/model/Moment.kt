package com.familyconnect.app.model

import java.time.Instant

internal data class Moment(
    val id: String,
    val familyId: String,
    val authorId: String,
    val authorName: String,
    val caption: String?,
    val place: MomentPlace?,
    val mediaIds: List<String>,
    val momentAt: Instant,
    val createdAt: Instant,
    val updatedAt: Instant,
    val reactions: ReactionSummary,
    val commentCount: Int = 0,
) {
    fun isOwnedBy(profileId: String?): Boolean = profileId != null && authorId == profileId
}

internal data class MomentEdit(val caption: String?, val clearPlace: Boolean = false)

internal data class MomentPlace(
    val label: String,
    val lat: Double?,
    val lon: Double?,
) {
    val hasCoordinates: Boolean get() = lat != null && lon != null
}

internal enum class ReactionType { LIKE, LOVE, HAHA, WOW, SAD }

internal data class ReactionSummary(
    val counts: Map<ReactionType, Int> = ReactionType.entries.associateWith { 0 },
    val myReaction: ReactionType? = null,
) {
    val total: Int get() = counts.values.sum()
}
