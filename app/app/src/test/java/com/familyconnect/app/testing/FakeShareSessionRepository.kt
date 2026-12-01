package com.familyconnect.app.testing

import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.repository.sharesessionrepository.ActiveShare
import com.familyconnect.app.repository.sharesessionrepository.LocationFix
import com.familyconnect.app.repository.sharesessionrepository.ShareSessionRepository
import com.familyconnect.app.repository.sharesessionrepository.StartShareCommand
import java.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow

internal class FakeShareSessionRepository : ShareSessionRepository {
    override val activeShare = MutableStateFlow<ActiveShare?>(null)
    val fix = LocationFix(10.0, 106.0, 12.0, Instant.parse("2026-11-28T09:59:58Z"))
    var fixResult: suspend () -> LocationFix = { fix }
    val startCalls = mutableListOf<StartShareCommand>()
    var startResult: suspend (StartShareCommand) -> ApiResult<ActiveShare> =
        { ApiResult.Success(ActiveShare("share-${it.commandId}", it.expiresAt)) }
    val published = mutableListOf<LocationFix>()
    var stopCalls = 0
    var stopResult: suspend () -> ApiResult<Unit> = { ApiResult.Success(Unit) }
    val expired = mutableListOf<String>()

    override suspend fun currentFix() = fixResult()

    override suspend fun start(command: StartShareCommand): ApiResult<ActiveShare> {
        startCalls += command
        return startResult(command).also { if (it is ApiResult.Success) activeShare.value = it.value }
    }

    override suspend fun publish(fix: LocationFix): ApiResult<Unit> {
        published += fix
        return ApiResult.Success(Unit)
    }

    override suspend fun stop(): ApiResult<Unit> {
        stopCalls++
        return stopResult().also { if (it is ApiResult.Success) activeShare.value = null }
    }

    override fun expire(shareId: String) {
        expired += shareId
        if (activeShare.value?.id == shareId) activeShare.value = null
    }
}
