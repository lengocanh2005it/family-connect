package com.familyconnect.app.repository.momentsrepository

import com.familyconnect.app.api.chat.ChatApi
import com.familyconnect.app.api.moments.MomentsApi
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.CreateCommentRequest
import com.familyconnect.app.dto.CreateMomentRequest
import com.familyconnect.app.dto.UpdateCommentRequest
import com.familyconnect.app.repository.chatrepository.ChatRepository
import javax.inject.Inject

/** Profile, family, member and media calls reuse the chat client and its caches. */
class MomentsRepositoryImpl @Inject constructor(
    private val api: MomentsApi,
    private val chatApi: ChatApi,
    private val chat: ChatRepository,
) : MomentsRepository {
    override suspend fun context(familyId: String?): ApiResult<MomentsContext?> {
        val me = when (val result = chat.myUserId()) {
            is ApiResult.Failure -> return result
            is ApiResult.Success -> result.value
        }
        val family = familyId ?: when (val result = chat.families()) {
            is ApiResult.Failure -> return result
            is ApiResult.Success -> result.value.firstOrNull()?.id ?: return ApiResult.Success(null)
        }
        return when (val members = chat.members(family)) {
            is ApiResult.Failure -> members
            is ApiResult.Success -> ApiResult.Success(MomentsContext(family, me, members.value.associate { it.userId to it.displayName }))
        }
    }

    override suspend fun feed(familyId: String, cursor: String?) = api.feed(familyId, cursor, PAGE_SIZE)

    override suspend fun uploadPhoto(familyId: String, jpeg: ByteArray): ApiResult<String> =
        when (val result = chatApi.uploadMedia(familyId, jpeg, "image/jpeg")) {
            is ApiResult.Failure -> result
            is ApiResult.Success -> ApiResult.Success(result.value.id)
        }

    override suspend fun create(familyId: String, request: CreateMomentRequest) = api.createMoment(familyId, request)

    override suspend fun moment(momentId: String) = api.moment(momentId)

    override suspend fun deleteMoment(momentId: String) = api.deleteMoment(momentId)

    override suspend fun comments(momentId: String, cursor: String?) = api.comments(momentId, cursor, PAGE_SIZE)

    override suspend fun addComment(momentId: String, requestId: String, body: String) =
        api.addComment(momentId, CreateCommentRequest(requestId, body))

    override suspend fun editComment(momentId: String, commentId: String, body: String) =
        api.editComment(momentId, commentId, UpdateCommentRequest(body))

    override suspend fun deleteComment(momentId: String, commentId: String) = api.deleteComment(momentId, commentId)

    override suspend fun photo(mediaId: String) = chat.photo(mediaId)

    private companion object {
        const val PAGE_SIZE = 20
    }
}
