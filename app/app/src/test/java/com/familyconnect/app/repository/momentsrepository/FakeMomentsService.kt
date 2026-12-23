package com.familyconnect.app.repository.momentsrepository

import com.familyconnect.app.api.moments.CommentBodyDto
import com.familyconnect.app.api.moments.CommentDto
import com.familyconnect.app.api.moments.CommentPageDto
import com.familyconnect.app.api.moments.MomentAuthorDto
import com.familyconnect.app.api.moments.MomentDto
import com.familyconnect.app.api.moments.MomentMediaDto
import com.familyconnect.app.api.moments.MomentPageDto
import com.familyconnect.app.api.moments.MomentsService
import com.familyconnect.app.api.moments.ReactionBodyDto
import com.familyconnect.app.api.moments.ReactionStateDto
import com.familyconnect.app.api.profile.OwnProfileDto
import com.familyconnect.app.api.profile.ProfileService
import kotlinx.coroutines.CompletableDeferred
import com.familyconnect.app.core.cache.CachePolicy
import com.familyconnect.app.core.cache.CachePurger
import com.familyconnect.app.core.cache.FakeCachePurger
import com.familyconnect.app.core.cache.FakeCacheDao
import com.familyconnect.app.core.cache.MutableClock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.Response

internal class FakeMomentsService(
    var pages: Map<String?, MomentPageDto> = mapOf(null to MomentPageDto(listOf(momentDto("moment-1")), nextCursor = null)),
    var commentPages: Map<String?, CommentPageDto> = mapOf(null to CommentPageDto(emptyList())),
) : MomentsService {
    val calls = mutableListOf<Pair<String, String?>>()
    val commentCalls = mutableListOf<Pair<String, String?>>()
    val updates = mutableListOf<Pair<String, JsonObject>>()
    val deletedMoments = mutableListOf<String>()
    val addedComments = mutableListOf<Pair<String, String>>()
    val addedCommentIds = mutableListOf<String?>()
    val editedComments = mutableListOf<Pair<String, String>>()
    val deletedComments = mutableListOf<String>()
    val reactionCalls = mutableListOf<Pair<String, String?>>()
    var reactionStatus = 200
    var reactionGate: CompletableDeferred<Unit>? = null
    var status = 200
    var offline = false
    var updateStatus = 200
    var deleteStatus = 204
    var commentsStatus = 200
    var addStatus = 201
    var editStatus = 200
    var deleteCommentStatus = 204
    var listGate: CompletableDeferred<Unit>? = null
    var commentsGate: CompletableDeferred<Unit>? = null
    var addGate: CompletableDeferred<Unit>? = null
    var editGate: CompletableDeferred<Unit>? = null
    var deleteCommentGate: CompletableDeferred<Unit>? = null
    private var nextComment = 1

    override suspend fun list(familyId: String, cursor: String?, limit: Int?): Response<MomentPageDto> {
        calls += familyId to cursor
        listGate?.await()
        if (offline) throw java.io.IOException("Synthetic offline")
        if (status != 200) return error(status)
        return Response.success(pages.getValue(cursor))
    }

    override suspend fun update(momentId: String, body: JsonObject): Response<MomentDto> {
        updates += momentId to body
        if (updateStatus != 200) return error(updateStatus)
        val old = pages.values.flatMap { it.items }.first { it.id == momentId }
        val clearPlace = "placeName" in body
        return Response.success(
            old.copy(
                caption = body["caption"]?.jsonPrimitive?.contentOrNull,
                placeName = if (clearPlace) null else old.placeName,
                lat = if (clearPlace) null else old.lat,
                lon = if (clearPlace) null else old.lon,
                updatedAt = "2026-12-03T09:00:00Z",
            ),
        )
    }

    override suspend fun delete(momentId: String): Response<Unit> {
        deletedMoments += momentId
        if (deleteStatus != 204) return error(deleteStatus)
        return Response.success<Unit>(204, null as Unit?)
    }

    override suspend fun comments(momentId: String, cursor: String?, limit: Int?): Response<CommentPageDto> {
        commentCalls += momentId to cursor
        if (commentsStatus != 200) return error(commentsStatus)
        val page = commentPages.getValue(cursor)
        commentsGate?.await()
        return Response.success(page)
    }

    override suspend fun addComment(momentId: String, body: CommentBodyDto): Response<CommentDto> {
        addedComments += momentId to body.body
        addedCommentIds += body.clientCommentId
        addGate?.await()
        if (addStatus != 201) return error(addStatus)
        return Response.success(201, commentDto("server-${nextComment++}", momentId = momentId, body = body.body))
    }

    override suspend fun editComment(commentId: String, body: CommentBodyDto): Response<CommentDto> {
        editedComments += commentId to body.body
        editGate?.await()
        if (editStatus != 200) return error(editStatus)
        return Response.success(commentDto(commentId, body = body.body, updatedAt = "2026-12-03T09:00:00Z"))
    }

    override suspend fun deleteComment(commentId: String): Response<Unit> {
        deletedComments += commentId
        deleteCommentGate?.await()
        if (deleteCommentStatus != 204) return error(deleteCommentStatus)
        return Response.success<Unit>(204, null as Unit?)
    }

    override suspend fun setReaction(momentId: String, body: ReactionBodyDto): Response<ReactionStateDto> {
        reactionCalls += momentId to body.type
        reactionGate?.await()
        if (reactionStatus != 200) return error(reactionStatus)
        return Response.success(ReactionStateDto(mapOf(body.type to 1), body.type))
    }

    override suspend fun removeReaction(momentId: String): Response<ReactionStateDto> {
        reactionCalls += momentId to null
        reactionGate?.await()
        if (reactionStatus != 200) return error(reactionStatus)
        return Response.success(ReactionStateDto(emptyMap(), null))
    }

    private fun <T> error(code: Int): Response<T> = Response.error(code, (if (code == 404) """{"code":"NOT_FOUND"}""" else "{}").toResponseBody("application/json".toMediaType()))
}

internal class FakeProfileService(var id: String = ME, var status: Int = 200) : ProfileService {
    var calls = 0

    override suspend fun me(): Response<OwnProfileDto> {
        calls++
        if (status != 200) return Response.error(status, (if (status == 404) """{"code":"NOT_FOUND"}""" else "{}").toResponseBody("application/json".toMediaType()))
        return Response.success(OwnProfileDto(id, "me@example.test", "Me"))
    }
}

internal const val ME = "user-1"
internal const val OTHER = "user-2"

internal fun momentDto(
    id: String,
    createdAt: String = "2026-12-02T08:00:00Z",
    placeName: String? = null,
    lat: Double? = null,
    lon: Double? = null,
    commentCount: Int = 0,
    reactionCounts: Map<String, Int> = emptyMap(),
    authorId: String = ME,
) = MomentDto(
    id = id,
    familyId = "family-1",
    authorId = authorId,
    requestId = "request-$id",
    author = MomentAuthorDto(authorId, if (authorId == ME) "Minh" else "Lan", avatarPath = null),
    caption = "Caption $id",
    placeName = placeName,
    lat = lat,
    lon = lon,
    momentAt = createdAt,
    createdAt = createdAt,
    updatedAt = createdAt,
    media = listOf(MomentMediaDto("$id-media-b", "image/jpeg", 10, 1), MomentMediaDto("$id-media-a", "image/jpeg", 10, 0)),
    commentCount = commentCount,
    reactionCounts = reactionCounts,
)

internal fun commentDto(
    id: String,
    momentId: String = "moment-1",
    body: String = "Comment $id",
    authorId: String = ME,
    createdAt: String = "2026-12-02T08:00:00Z",
    updatedAt: String = createdAt,
) = CommentDto(
    id = id,
    momentId = momentId,
    authorId = authorId,
    author = MomentAuthorDto(authorId, if (authorId == ME) "Minh" else "Lan", avatarPath = null),
    body = body,
    createdAt = createdAt,
    updatedAt = updatedAt,
)

internal fun momentsRepository(
    service: MomentsService = FakeMomentsService(),
    profiles: ProfileService = FakeProfileService(),
    dao: FakeCacheDao = FakeCacheDao(),
    policy: CachePolicy = CachePolicy(MutableClock()),
    purger: CachePurger? = null,
): MomentsRepositoryImpl {
    lateinit var repository: MomentsRepositoryImpl
    val cachePurger = purger ?: FakeCachePurger(dao, policy) { repository.clear() }
    repository = MomentsRepositoryImpl(service, profiles, Json { ignoreUnknownKeys = true }, dao, policy, cachePurger)
    return repository
}

internal fun JsonObject.text(key: String): String? = (get(key) as? JsonPrimitive)?.contentOrNull
