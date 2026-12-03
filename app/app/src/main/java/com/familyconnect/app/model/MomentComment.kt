package com.familyconnect.app.model

import java.time.Instant

internal data class MomentComment(
    val id: String,
    val momentId: String,
    val authorId: String,
    val authorName: String,
    val text: String,
    val createdAt: Instant,
    val updatedAt: Instant = createdAt,
    val pending: Boolean = false,
) {
    val isEdited: Boolean get() = updatedAt.isAfter(createdAt.plusSeconds(1))
}

internal data class CommentPage(val items: List<MomentComment>, val nextCursor: String?)
