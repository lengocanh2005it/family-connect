package com.familyconnect.app.ui.home.places

import androidx.lifecycle.SavedStateHandle
import com.familyconnect.app.api.chat.ChatRepository
import com.familyconnect.app.api.chat.ConversationDto
import com.familyconnect.app.api.chat.MessageDto
import com.familyconnect.app.api.location.*
import com.familyconnect.app.core.arrived.ArrivedCommand
import com.familyconnect.app.core.arrived.ArrivedStore
import com.familyconnect.app.core.arrived.Arrivals
import com.familyconnect.app.core.cache.CachePolicy
import com.familyconnect.app.core.cache.FakeCacheDao
import com.familyconnect.app.core.cache.FamilyConnectDatabase
import com.familyconnect.app.core.cache.RoomCachePurger
import com.familyconnect.app.core.drafts.FakeDraftDao
import com.familyconnect.app.core.network.AccessToken
import com.familyconnect.app.core.network.AccessTokenProvider
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.core.outbox.CountingScheduler
import com.familyconnect.app.core.outbox.FakeOutboxDao
import com.familyconnect.app.core.outbox.MomentDelivery
import com.familyconnect.app.core.outbox.OutboxEntity
import com.familyconnect.app.core.outbox.OutboxState
import com.familyconnect.app.core.outbox.RoomMessageOutbox
import com.familyconnect.app.di.NetworkModule
import com.familyconnect.app.repository.momentsrepository.MomentsRepository
import dagger.Lazy
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ArrivedViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before fun setMain() = Dispatchers.setMain(dispatcher)
    @After fun resetMain() = Dispatchers.resetMain()

    private val dao = FakeOutboxDao()
    private val places = FakePlacesRepository()
    private var now = Instant.parse("2026-12-11T08:00:00Z")
    private val clock = object : Clock() {
        override fun instant() = now
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId) = this
    }
    private val policy = CachePolicy(clock)
    private var token: AccessToken? = AccessToken("header.eyJzdWIiOiJtZSJ9.signature", 1, 0)
    private val tokens = object : AccessTokenProvider {
        override fun current() = token
        override suspend fun refresh(expired: AccessToken) = token
    }
    private var lookupError: ApiError? = null
    private var sendError: ApiError? = null
    private var senderLanguage = "en"
    private var beforeSend: suspend () -> Unit = {}
    private val posts = mutableListOf<Pair<String, String>>()
    private var sendCalls = 0
    private val chat = mockk<ChatRepository> {
        coEvery { groupConversation(any()) } answers {
            lookupError?.let { ApiResult.Failure(it) }
                ?: ApiResult.Success(ConversationDto("conv-1", "family", "GROUP", "2026-12-11T08:00:00Z"))
        }
        coEvery { send(any(), any(), any(), any()) } coAnswers {
            beforeSend()
            sendCalls++
            sendError?.let { ApiResult.Failure(it) } ?: run {
                posts += secondArg<String>() to thirdArg<String>()
                ApiResult.Success(MessageDto("s", "conv-1", "me", secondArg(), "TEXT", thirdArg(), "2026-12-11T08:00:00Z"))
            }
        }
    }
    private val scheduler = CountingScheduler()
    private val moments = object : MomentDelivery {
        override suspend fun deliver(item: OutboxEntity, epoch: Long, session: AccessToken) = false
    }
    private var commands = 0

    /** One app process over the same stored rows; a second one is a restart. */
    private inner class Process {
        val outbox = RoomMessageOutbox(dao, chat, scheduler, clock, policy, tokens, Json, moments, places)
        val arrivals = Arrivals(outbox, Json) { placeName ->
            if (senderLanguage == "vi") "Đã đến $placeName" else "Arrived at $placeName"
        }
        val vm = ArrivedViewModel(
            arrivals, clock, SavedStateHandle(mapOf("familyId" to "family")),
        ) { "command-${++commands}" }
        val arrival get() = vm.state.value.arrivals.single()
    }

    private val school = place("school", "School", PlaceVisibility.SHARED)
    private val clinic = place("clinic", "Clinic", PlaceVisibility.PRIVATE)
    private fun place(id: String, name: String, visibility: PlaceVisibility) =
        SavedPlace(id, "family", "me", "2026-12-10T08:00:00Z", name, null, 10.0, 106.0, 100, visibility)

    private val checkInId = ArrivedCommand.checkInRequestId("command-1")
    private val messageId = ArrivedCommand.messageId("command-1")

    private fun offline() {
        lookupError = ApiError.Network
        sendError = ApiError.Network
        places.submitError = ApiError.Network
    }

    private fun online() {
        lookupError = null
        sendError = null
        places.submitError = null
        places.submissions.clear()
        sendCalls = 0
    }

    private fun test(body: suspend TestScope.() -> Unit) = runTest(dispatcher) { body() }

    @Test fun `a double tap or a tap just after sending keeps one command`() = test {
        val app = Process()
        app.vm.arrive(school)
        app.vm.arrive(school)
        advanceUntilIdle()
        app.vm.arrive(school)
        advanceUntilIdle()

        assertEquals(setOf(checkInId, messageId), dao.rows.value.keys)
        assertEquals(listOf(checkInId), places.submissions.map { it.requestId })
        assertEquals(listOf(messageId to "Arrived at School"), posts)
        assertEquals(OutboxState.SENT to OutboxState.SENT, app.arrival.checkIn to app.arrival.message)

        now = now.plusSeconds(61)
        app.vm.arrive(school)
        advanceUntilIdle()
        assertEquals(2, places.submissions.size)
        assertEquals(2, posts.size)
    }

    @Test fun `the check-in is a manual IN without coordinates`() = test {
        Process().vm.arrive(school)
        advanceUntilIdle()

        val input = places.submissions.single()
        val json = NetworkModule.json()
        val fields = json.parseToJsonElement(json.encodeToString(CheckInInput.serializer(), input)).jsonObject
        assertEquals(setOf("placeId", "requestId", "type", "source"), fields.keys)
        assertEquals("IN", fields.getValue("type").jsonPrimitive.content)
        assertEquals("MANUAL", fields.getValue("source").jsonPrimitive.content)
    }

    @Test fun `offline both halves wait and each is delivered once after a restart`() = test {
        offline()
        val first = Process()
        first.vm.arrive(school)
        advanceUntilIdle()
        first.vm.arrive(school)
        advanceUntilIdle()
        assertEquals(OutboxState.QUEUED to OutboxState.QUEUED, first.arrival.checkIn to first.arrival.message)
        assertEquals(2, dao.rows.value.size)

        online()
        val restarted = Process()
        assertTrue(restarted.outbox.flush())
        assertTrue(restarted.outbox.flush())
        advanceUntilIdle()

        assertEquals(listOf(checkInId), places.submissions.map { it.requestId })
        assertEquals(listOf(messageId to "Arrived at School"), posts)
        assertEquals(OutboxState.SENT to OutboxState.SENT, restarted.arrival.checkIn to restarted.arrival.message)
    }

    @Test fun `both entries are stored before the network and survive the process dying mid-send`() = test {
        var storedAtFirstCall = 0
        places.beforeCheckIn = { storedAtFirstCall = dao.rows.value.size; awaitCancellation() }
        beforeSend = { awaitCancellation() }
        Process().vm.arrive(school)
        advanceUntilIdle()
        assertEquals(2, storedAtFirstCall)

        places.beforeCheckIn = {}
        beforeSend = {}
        now = now.plusSeconds(61)
        val restarted = Process()
        assertTrue(restarted.outbox.flush())

        assertEquals(listOf(checkInId), places.submissions.map { it.requestId })
        assertEquals(listOf(messageId to "Arrived at School"), posts)
    }

    @Test fun `a waiting check-in does not hold back the message`() = test {
        offline()
        val app = Process()
        app.vm.arrive(school)
        advanceUntilIdle()
        online()
        places.submitError = ApiError.Unexpected(500, null)

        assertFalse(app.outbox.flush())
        advanceUntilIdle()
        assertEquals(OutboxState.QUEUED to OutboxState.SENT, app.arrival.checkIn to app.arrival.message)

        places.submitError = null
        assertTrue(app.outbox.flush())
        assertEquals(1, posts.size)
    }

    @Test fun `a waiting message does not hold back the check-in`() = test {
        sendError = ApiError.Network
        val app = Process()
        app.vm.arrive(school)
        advanceUntilIdle()
        assertEquals(OutboxState.SENT to OutboxState.QUEUED, app.arrival.checkIn to app.arrival.message)

        sendError = null
        assertTrue(app.outbox.flush())
        assertEquals(1, places.submissions.size)
        assertEquals(listOf(messageId to "Arrived at School"), posts)
    }

    @Test fun `retry keeps the sender language used when the arrival was stored`() = test {
        sendError = ApiError.Network
        val app = Process()
        app.vm.arrive(school)
        advanceUntilIdle()
        assertEquals(OutboxState.SENT to OutboxState.QUEUED, app.arrival.checkIn to app.arrival.message)

        senderLanguage = "vi"
        sendError = null
        app.vm.retry(app.arrival.messageId)
        advanceUntilIdle()

        assertEquals(listOf(messageId to "Arrived at School"), posts)
        assertEquals(OutboxState.SENT, app.arrival.message)
    }

    @Test fun `permanent errors stop retrying, show not sent and each half is retried alone`() = test {
        val errors = listOf(
            ApiError.Validation("bad"), ApiError.Unexpected(403, "FORBIDDEN"),
            ApiError.Unexpected(404, "NOT_FOUND"), ApiError.Unexpected(409, "REQUEST_ID_CONFLICT"),
        )
        for (error in errors) {
            dao.rows.value = emptyMap()
            commands = 0
            posts.clear()
            online()
            places.submitError = error
            sendError = error
            val app = Process()
            app.vm.arrive(school)
            advanceUntilIdle()
            assertTrue(app.outbox.flush())
            advanceUntilIdle()

            assertEquals("$error", OutboxState.FAILED to OutboxState.FAILED, app.arrival.checkIn to app.arrival.message)
            assertEquals("$error", 1 to 1, places.submissions.size to sendCalls)

            places.submitError = null
            app.vm.retry(app.arrival.checkInId)
            advanceUntilIdle()
            assertEquals("$error", OutboxState.SENT to OutboxState.FAILED, app.arrival.checkIn to app.arrival.message)
            assertEquals("$error", 1, sendCalls)

            sendError = null
            app.vm.retry(app.arrival.messageId)
            advanceUntilIdle()
            assertEquals("$error", OutboxState.SENT to OutboxState.SENT, app.arrival.checkIn to app.arrival.message)
            assertEquals("$error", 2, places.submissions.size)
            assertEquals("$error", listOf(checkInId, checkInId), places.submissions.map { it.requestId })
            assertEquals("$error", listOf(messageId to "Arrived at School"), posts)
        }
    }

    @Test fun `a private place stores and sends nothing before confirmation and cancel does nothing`() = test {
        val app = Process()
        app.vm.arrive(clinic)
        advanceUntilIdle()
        assertEquals(clinic, (app.vm.state.value as ArrivedState.ConfirmPrivate).place)
        app.vm.cancel()
        advanceUntilIdle()

        assertTrue(app.vm.state.value is ArrivedState.Ready)
        assertTrue(dao.rows.value.isEmpty())
        assertTrue(places.submissions.isEmpty())
        assertTrue(posts.isEmpty())
        assertEquals(0, scheduler.scheduled)

        app.vm.arrive(clinic)
        advanceUntilIdle()
        app.vm.confirm()
        app.vm.confirm()
        advanceUntilIdle()
        assertEquals(1, places.submissions.size)
        assertEquals(listOf("Arrived at Clinic"), posts.map { it.second })

        now = now.plusSeconds(61)
        app.vm.arrive(clinic)
        advanceUntilIdle()
        assertTrue(app.vm.state.value is ArrivedState.ConfirmPrivate)
        assertEquals(1, posts.size)
    }

    private fun purger(): RoomCachePurger {
        val database = mockk<FamilyConnectDatabase> {
            every { outboxDao() } returns dao
            every { cacheDao() } returns FakeCacheDao()
            every { draftDao() } returns FakeDraftDao()
            every { clearAllTables() } answers { dao.rows.value = emptyMap() }
        }
        return RoomCachePurger(
            database, policy, Lazy { mockk<MomentsRepository>(relaxed = true) }, scheduler, mockk(relaxed = true), Json,
        )
    }

    @Test fun `leaving the family between storing and delivering brings neither entry back`() = test {
        val app = Process()
        assertEquals(ArrivedStore.STORED, app.arrivals.store("command-1", school, privateNameConfirmed = false))
        assertEquals(2, dao.rows.value.size)
        purger().purgeFamily("family")

        app.arrivals.deliver("command-1")

        assertTrue(dao.rows.value.isEmpty())
        assertTrue(posts.isEmpty())
        assertTrue(places.submissions.isEmpty())
    }

    @Test fun `leaving the family or signing out removes both entries, also mid-send`() = test {
        val purger = purger()
        val app = Process()
        places.beforeCheckIn = { purger.purgeFamily("family") }
        app.vm.arrive(school)
        advanceUntilIdle()
        assertTrue(dao.rows.value.isEmpty())
        assertTrue(app.vm.state.value.arrivals.isEmpty())

        places.beforeCheckIn = {}
        offline()
        app.vm.arrive(school)
        advanceUntilIdle()
        assertEquals(2, dao.rows.value.size)
        // Sign-out wipes the database on Dispatchers.IO, so it is awaited here rather than from inside a request.
        purger.purgeAll()
        advanceUntilIdle()
        assertTrue(dao.rows.value.isEmpty())
        assertTrue(app.vm.state.value.arrivals.isEmpty())
    }

    @Test fun `a sent check-in joins the timeline once`() = test {
        Process().vm.arrive(school)
        val timeline = CheckInViewModel(places, SavedStateHandle(mapOf("familyId" to "family")), { emptyMap() }) { error("no GPS") }
        val app = Process()
        advanceUntilIdle()
        val event = app.arrival.event!!

        timeline.include(listOf(event))
        timeline.include(listOf(event))

        assertEquals(listOf(event), (timeline.state.value as CheckInState.Content).data.events)
        assertEquals(CheckInVerification.UNVERIFIED, event.verification)
    }
}
