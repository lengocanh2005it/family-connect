package com.familyconnect.app.repository.privacyrepository

import com.familyconnect.app.api.family.FamilyApi
import com.familyconnect.app.api.privacy.PrivacyApi
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.DeletionRequestDto
import com.familyconnect.app.dto.MyPrivacyDto
import com.familyconnect.app.dto.OwnProfileDto
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class PrivacyRepositoryImplTest {
    private val stopResults = mutableMapOf<String, ApiResult<Unit>>()
    private val stopCalls = mutableListOf<String>()

    private val api = object : PrivacyApi {
        override suspend fun privacy(): ApiResult<MyPrivacyDto> = ApiResult.Success(MyPrivacyDto(emptyList()))
        override suspend fun rename(displayName: String): ApiResult<OwnProfileDto> = error("unused")
        override suspend fun stopShare(shareId: String): ApiResult<Unit> {
            stopCalls += shareId
            return stopResults[shareId] ?: ApiResult.Success(Unit)
        }
        override suspend fun requestDeletion(): ApiResult<DeletionRequestDto> = error("unused")
    }

    // stopAll never touches the family routes.
    private val repository = PrivacyRepositoryImpl(api, java.lang.reflect.Proxy.newProxyInstance(
        FamilyApi::class.java.classLoader, arrayOf(FamilyApi::class.java),
    ) { _, _, _ -> error("unused") } as FamilyApi)

    @Test fun triesEveryShareAndTreatsAGoneShareAsStopped() = runTest {
        stopResults["s1"] = ApiResult.Failure(ApiError.Unexpected(404, "NOT_FOUND"))
        stopResults["s2"] = ApiResult.Failure(ApiError.Unexpected(410, "GONE"))
        assertEquals(ApiResult.Success(Unit), repository.stopAll(listOf("s1", "s2", "s3")))
        assertEquals(listOf("s1", "s2", "s3"), stopCalls)
    }

    @Test fun anyShareStillRunningFailsAfterTryingTheRest() = runTest {
        stopResults["s1"] = ApiResult.Failure(ApiError.Network)
        assertEquals(ApiResult.Failure(ApiError.Network), repository.stopAll(listOf("s1", "s2")))
        assertEquals(listOf("s1", "s2"), stopCalls)
    }
}
