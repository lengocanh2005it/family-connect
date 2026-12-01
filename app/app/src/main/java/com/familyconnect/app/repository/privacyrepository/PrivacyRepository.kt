package com.familyconnect.app.repository.privacyrepository

import com.familyconnect.app.api.family.FamilyApi
import com.familyconnect.app.api.privacy.PrivacyApi
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.DeletionRequestDto
import com.familyconnect.app.dto.MyActiveShareDto
import com.familyconnect.app.dto.MyFamilyDto
import com.familyconnect.app.dto.OwnProfileDto
import javax.inject.Inject
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** Everything the Settings screen shows: who I am, what I share with whom, and my families. */
data class PrivacyOverview(
    val profile: OwnProfileDto,
    val shares: List<MyActiveShareDto>,
    val families: List<MyFamilyDto>,
)

/** F22 Settings and privacy (W3-N2). */
interface PrivacyRepository {
    suspend fun overview(): ApiResult<PrivacyOverview>
    suspend fun rename(displayName: String): ApiResult<OwnProfileDto>

    /**
     * Stops every share in [shareIds], trying all of them even when one fails. A share that is already
     * gone (404/410) counts as stopped. Fails with the first error when any share is still running.
     */
    suspend fun stopAll(shareIds: List<String>): ApiResult<Unit>
    suspend fun requestDeletion(): ApiResult<DeletionRequestDto>
}

class PrivacyRepositoryImpl @Inject constructor(
    private val privacy: PrivacyApi,
    private val families: FamilyApi,
) : PrivacyRepository {
    override suspend fun overview(): ApiResult<PrivacyOverview> = coroutineScope {
        val me = async { families.me() }
        val shares = async { privacy.privacy() }
        val mine = async { families.myFamilies() }
        val profile = when (val result = me.await()) {
            is ApiResult.Failure -> return@coroutineScope result
            is ApiResult.Success -> result.value
        }
        val active = when (val result = shares.await()) {
            is ApiResult.Failure -> return@coroutineScope result
            is ApiResult.Success -> result.value.shares
        }
        when (val result = mine.await()) {
            is ApiResult.Failure -> result
            is ApiResult.Success -> ApiResult.Success(PrivacyOverview(profile, active, result.value))
        }
    }

    override suspend fun rename(displayName: String) = privacy.rename(displayName)

    override suspend fun stopAll(shareIds: List<String>): ApiResult<Unit> {
        val failures = shareIds.map { privacy.stopShare(it) }
            .filterIsInstance<ApiResult.Failure>()
            .filterNot { (it.error as? ApiError.Unexpected)?.status in GONE }
        return failures.firstOrNull() ?: ApiResult.Success(Unit)
    }

    override suspend fun requestDeletion() = privacy.requestDeletion()

    private companion object {
        val GONE = setOf(404, 410)
    }
}
