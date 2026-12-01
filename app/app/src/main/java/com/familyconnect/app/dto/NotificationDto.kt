package com.familyconnect.app.dto

import kotlinx.serialization.Serializable

/** Mirrors `NotificationDto` of `GET /v1/notifications` (API notifications.dto.ts). Times are ISO-8601 strings. */
@Serializable
data class NotificationDto(
    val id: String,
    val familyId: String,
    /** MEMBER_JOINED, COMMENT_ADDED, CHECKIN_CREATED, DM_RECEIVED or GROUP_MESSAGES. */
    val type: String,
    /** PROFILE, COMMENT, CHECKIN, MESSAGE or CONVERSATION (fixed by [type]). */
    val entityType: String,
    val entityId: String,
    val parentId: String?,
    val actorId: String?,
    val actorDisplayName: String?,
    val count: Int,
    val latestAt: String,
    val readAt: String?,
    val createdAt: String,
)

@Serializable
data class NotificationPageDto(val items: List<NotificationDto>, val nextCursor: String?)

@Serializable
data class UnreadCountDto(val count: Int)
