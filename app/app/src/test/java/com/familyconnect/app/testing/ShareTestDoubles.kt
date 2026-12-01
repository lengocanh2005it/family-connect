package com.familyconnect.app.testing

import com.familyconnect.app.api.share.ShareApi
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.CreateShareRequest
import com.familyconnect.app.dto.PublishLocationRequest
import com.familyconnect.app.dto.ShareDto
import com.familyconnect.app.dto.ShareListDto
import com.familyconnect.app.repository.sharesessionrepository.ActiveShare
import com.familyconnect.app.repository.sharesessionrepository.ActiveShareStore
import com.familyconnect.app.repository.sharesessionrepository.CurrentProfileSource
import com.familyconnect.app.repository.sharesessionrepository.LocationFix
import com.familyconnect.app.repository.sharesessionrepository.LocationFixSource

// Test doubles for ShareSessionRepositoryImpl. The API fake answers as profile [FakeShareApi.owner].

internal class FakeShareApi(var owner: String = "u1") : ShareApi {
    val created = mutableListOf<CreateShareRequest>()
    val published = mutableListOf<PublishLocationRequest>()
    val stopped = mutableListOf<String>()
    var publishResult: ApiResult<Unit> = ApiResult.Success(Unit)
    var stopResult: ApiResult<Unit> = ApiResult.Success(Unit)

    /** Shares the server still runs, for every profile. `create` adds, a successful `stop` removes. */
    val running = mutableListOf<ShareDto>()
    var listCalls = 0
    /** Overrides the list answer, e.g. a network failure. */
    var listResult: ApiResult<ShareListDto>? = null
    /** Runs once, after the answer is taken and before it is returned: lets a test hold a stale answer. */
    var beforeListReturns: (suspend () -> Unit)? = null

    override suspend fun create(request: CreateShareRequest): ApiResult<ShareDto> {
        created += request
        return ApiResult.Success(
            ShareDto(
                id = "share-${created.size}",
                familyId = request.familyId,
                ownerUserId = owner,
                state = "ACTIVE",
                visibilityMode = if (request.recipients == null) "FAMILY" else "RECIPIENTS",
                startedAt = "2026-11-28T10:00:00Z",
                expiresAt = request.expiry,
                recipients = request.recipients ?: emptyList(),
            ).also { running += it },
        )
    }

    override suspend fun listMyActive(): ApiResult<ShareListDto> {
        listCalls++
        val answer = listResult ?: ApiResult.Success(ShareListDto(running.filter { it.ownerUserId == owner }))
        beforeListReturns?.let { hook ->
            beforeListReturns = null
            hook()
        }
        return answer
    }

    override suspend fun publish(shareId: String, request: PublishLocationRequest): ApiResult<Unit> {
        published += request
        return publishResult
    }

    override suspend fun stop(shareId: String): ApiResult<Unit> {
        stopped += shareId
        if (stopResult is ApiResult.Success) running.removeAll { it.id == shareId }
        return stopResult
    }
}

internal class MemoryActiveShareStore : ActiveShareStore {
    var share: ActiveShare? = null
    var nextSeq = 0
    override suspend fun read() = share
    override suspend fun write(share: ActiveShare) { this.share = share; nextSeq = 0 }
    override suspend fun clear() { share = null; nextSeq = 0 }
    override suspend fun readNextSeq() = nextSeq
    override suspend fun writeNextSeq(seq: Int) { nextSeq = seq }
}

internal class FixedFixSource(private val fix: LocationFix) : LocationFixSource {
    override suspend fun currentFix() = fix
}

/** The signed-in profile; null plays "cannot check right now". */
internal class FakeProfileSource(var profileId: String? = "u1") : CurrentProfileSource {
    override suspend fun currentProfileId() = profileId
}
