package com.familyconnect.app.repository.notificationrepository

import com.familyconnect.app.api.notifications.NotificationsApi
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.NotificationDto
import com.familyconnect.app.dto.NotificationPageDto
import com.familyconnect.app.dto.UnreadCountDto
import com.familyconnect.app.testing.MutableClock
import com.familyconnect.app.testing.inMemoryDatabase
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class NotificationRepositoryImplTest {
    private val db = inMemoryDatabase()

    @After fun closeDb() = db.close()

    private class FakeApi : NotificationsApi {
        var list: ApiResult<NotificationPageDto> = ApiResult.Success(
            NotificationPageDto(listOf(notification("n2"), notification("n1")), nextCursor = "older"),
        )
        override suspend fun list(cursor: String?) = list
        override suspend fun unreadCount() = ApiResult.Success(UnreadCountDto(0))
        override suspend fun markRead(id: String) = ApiResult.Success(Unit)
        override suspend fun markAllRead() = ApiResult.Success(Unit)
    }

    @Test fun offlineShowsTheSavedNewestPageWithNothingOlder() = runTest {
        val api = FakeApi()
        val repository = NotificationRepositoryImpl(api, db.cacheDao(), MutableClock())
        repository.page(null)
        api.list = ApiResult.Failure(ApiError.Network)

        val page = (repository.page(null) as ApiResult.Success).value

        assertEquals(listOf("n2", "n1"), page.items.map { it.id })
        assertEquals(null, page.nextCursor)
        assertEquals(ApiResult.Failure(ApiError.Network), repository.page("older"))
    }

    @Test fun offlineBeforeAnyFetchIsAFailure() = runTest {
        val api = FakeApi().apply { list = ApiResult.Failure(ApiError.Network) }
        val repository = NotificationRepositoryImpl(api, db.cacheDao(), MutableClock())
        assertEquals(ApiResult.Failure(ApiError.Network), repository.page(null))
    }

    private companion object {
        fun notification(id: String) = NotificationDto(
            id, "home", "MEMBER_JOINED", "PROFILE", "user-$id", null, "user-$id", "Anh", 1,
            "2026-12-01T10:00:00Z", null, "2026-12-01T10:00:00Z",
        )
    }
}
