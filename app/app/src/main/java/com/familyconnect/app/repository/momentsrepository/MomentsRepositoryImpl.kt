package com.familyconnect.app.repository.momentsrepository

import com.familyconnect.app.api.chat.ChatApi
import com.familyconnect.app.api.moments.MomentsApi
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.CreateCommentRequest
import com.familyconnect.app.dto.CreateMomentRequest
import com.familyconnect.app.dto.ReactionType
import com.familyconnect.app.dto.UpdateCommentRequest
import com.familyconnect.app.repository.chatrepository.ChatRepository
import com.familyconnect.app.repository.familyContext
import javax.inject.Inject

/** Profile, family, member and media calls reuse the chat client and its caches. */
class MomentsRepositoryImpl @Inject constructor(
    private val api: MomentsApi,
    private val chatApi: ChatApi,
    private val chat: ChatRepository,
) : MomentsRepository {
    override suspend fun context(familyId: String?) = chat.familyContext(familyId)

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

    override suspend fun setReaction(momentId: String, type: ReactionType) = api.setReaction(momentId, type)

    override suspend fun removeReaction(momentId: String) = api.removeReaction(momentId)

    override suspend fun photo(mediaId: String) = chat.photo(mediaId)

    private companion object {
        const val PAGE_SIZE = 20
    }
}
