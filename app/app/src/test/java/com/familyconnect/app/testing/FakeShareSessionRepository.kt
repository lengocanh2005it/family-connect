package com.familyconnect.app.testing

import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.repository.sharesessionrepository.ActiveShare
import com.familyconnect.app.repository.sharesessionrepository.LocationFix
import com.familyconnect.app.repository.sharesessionrepository.ShareSessionRepository
import com.familyconnect.app.repository.sharesessionrepository.ShareSessionRepositoryImpl
import com.familyconnect.app.repository.sharesessionrepository.StartShareCommand
import java.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow

/** In-memory [ShareSessionRepository]. [saved] plays the persisted share that [restore] loads. */
internal class FakeShareSessionRepository(var saved: ActiveShare? = null) : ShareSessionRepository {
    override val activeShare = MutableStateFlow<ActiveShare?>(null)
    /** Calls in order, e.g. "stopForSignOut", so tests can check sequencing with other fakes. */
    val log = mutableListOf<String>()
    val fix = LocationFix(10.0, 106.0, 12.0, Instant.parse("2026-11-28T09:59:58Z"))
    var fixResult: suspend () -> LocationFix = { fix }
    val startCalls = mutableListOf<StartShareCommand>()
    var startResult: suspend (StartShareCommand) -> ApiResult<ActiveShare> =
        { ApiResult.Success(ActiveShare("share-${it.commandId}", "u1", it.familyId, it.expiresAt, it.recipients)) }
    val published = mutableListOf<LocationFix>()
    var stopCalls = 0
    var stopResult: suspend () -> ApiResult<Unit> = { ApiResult.Success(Unit) }
    val expired = mutableListOf<String>()

    override suspend fun restore() {
        if (activeShare.value == null) activeShare.value = saved
    }

    override suspend fun currentFix() = fixResult()

    override suspend fun start(command: StartShareCommand): ApiResult<ActiveShare> {
        startCalls += command
        if (activeShare.value != null) return ApiResult.Failure(ApiError.Unexpected(null, ShareSessionRepositoryImpl.SHARE_ALREADY_ACTIVE))
        return startResult(command).also { if (it is ApiResult.Success) activeShare.value = it.value }
    }

    /** Like the real repository, a 404 or 410 ends the share locally. */
    var publishResult: suspend (LocationFix) -> ApiResult<Unit> = { ApiResult.Success(Unit) }

    override suspend fun publish(fix: LocationFix): ApiResult<Unit> {
        published += fix
        return publishResult(fix).also {
            val status = ((it as? ApiResult.Failure)?.error as? ApiError.Unexpected)?.status
            if (status == 404 || status == 410) clear()
        }
    }

    override suspend fun stop(): ApiResult<Unit> {
        stopCalls++
        return stopResult().also { if (it is ApiResult.Success) clear() }
    }

    override suspend fun stopForSignOut() {
        log += "stopForSignOut"
        clear()
    }

    override suspend fun expire(shareId: String) {
        expired += shareId
        if (activeShare.value?.id == shareId) clear()
    }

    private fun clear() {
        activeShare.value = null
        saved = null
    }
}
