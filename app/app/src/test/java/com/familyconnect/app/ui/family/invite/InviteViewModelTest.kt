package com.familyconnect.app.ui.family.invite

import app.cash.turbine.test
import com.familyconnect.app.core.network.ApiError
import com.familyconnect.app.core.network.ApiResult
import com.familyconnect.app.dto.ClaimedFamily
import com.familyconnect.app.dto.CreatedInvite
import com.familyconnect.app.model.InviteQrPayload
import com.familyconnect.app.repository.inviterepository.InviteRepository
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class InviteViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    @get:Rule val mainDispatcherRule = object : TestWatcher() {
        override fun starting(description: Description) { Dispatchers.setMain(dispatcher) }
        override fun finished(description: Description) { Dispatchers.resetMain() }
    }

    private val start = Instant.parse("2026-12-01T00:00:00Z")
    private val owned = ClaimedFamily("family-id", "Test family", "OWNER")
    private val payload = InviteQrPayload("api.example.com")

    private fun ready(token: String, secondsLeft: Long) =
        InviteUiState.Ready("Test family", token, "https://api.example.com/join#$token", secondsLeft)

    /** Wall clock that moves with the test scheduler's virtual time. */
    private fun TestScope.clock() = object : Clock() {
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId): Clock = this
        override fun instant(): Instant = start.plusMillis(testScheduler.currentTime)
    }

    private class FakeInviteRepository(private val clock: Clock) : InviteRepository {
        var families: ApiResult<List<ClaimedFamily>> = ApiResult.Success(emptyList())
        var lifetimeSeconds = 60L
        var failure: ApiError? = null
        val created = mutableListOf<String>()
        var familyLoads = 0

        override suspend fun claim(token: String): ApiResult<ClaimedFamily> = error("not used when inviting")
        override suspend fun myFamilies(): ApiResult<List<ClaimedFamily>> {
            familyLoads++
            return families
        }
        override suspend fun createInvite(familyId: String): ApiResult<CreatedInvite> {
            failure?.let { return ApiResult.Failure(it) }
            created += familyId
            val token = "0123456789ABCD%02d".format(created.size)
            return ApiResult.Success(CreatedInvite(token, clock.instant().plusSeconds(lifetimeSeconds).toString()))
        }
    }

    private fun TestScope.ownerRepository() = FakeInviteRepository(clock()).apply {
        families = ApiResult.Success(listOf(ClaimedFamily("other", "Joined family", "MEMBER"), owned))
    }

    @Test
    fun ownerSeesTheTokenAsQrAndCodeWithALiveCountdown() = runTest(dispatcher) {
        val repository = ownerRepository()
        val vm = InviteViewModel(repository, clock(), payload)
        vm.state.test {
            assertEquals(InviteUiState.Loading, awaitItem())
            val ready = awaitItem() as InviteUiState.Ready
            assertEquals(ready("0123456789ABCD01", 60), ready)
            assertEquals("https://api.example.com/join#0123456789ABCD01", ready.qrPayload)
            assertEquals("0123-4567-89AB-CD01", ready.displayCode)
            assertEquals(59L, (awaitItem() as InviteUiState.Ready).secondsLeft)
            assertEquals(58L, (awaitItem() as InviteUiState.Ready).secondsLeft)
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(listOf("family-id"), repository.created)
    }

    @Test
    fun expiredInviteIsReplacedByANewOne() = runTest(dispatcher) {
        val repository = ownerRepository()
        val vm = InviteViewModel(repository, clock(), payload)
        runCurrent()
        advanceTimeBy(59_000)
        runCurrent()
        assertEquals(ready("0123456789ABCD01", 1), vm.state.value)
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(ready("0123456789ABCD02", 60), vm.state.value)
        assertEquals(1, repository.familyLoads)
    }

    @Test
    fun automaticRenewalStopsAfterAnHourAndTheOwnerCanStartAgain() = runTest(dispatcher) {
        val repository = ownerRepository().apply { lifetimeSeconds = 900 }
        val vm = InviteViewModel(repository, clock(), payload)
        advanceUntilIdle()
        assertEquals(InviteUiState.Expired, vm.state.value)
        assertEquals(4, repository.created.size)
        vm.generate()
        runCurrent()
        assertEquals("0123456789ABCD05", (vm.state.value as InviteUiState.Ready).token)
    }

    @Test
    fun newCodeReplacesTheCurrentInviteAndItsCountdown() = runTest(dispatcher) {
        val repository = ownerRepository()
        val vm = InviteViewModel(repository, clock(), payload)
        runCurrent()
        advanceTimeBy(30_000)
        vm.generate()
        runCurrent()
        assertEquals(ready("0123456789ABCD02", 60), vm.state.value)
        advanceTimeBy(31_000)
        runCurrent()
        assertEquals(ready("0123456789ABCD02", 29), vm.state.value)
    }

    @Test
    fun memberWithoutAnOwnedFamilyCannotInvite() = runTest(dispatcher) {
        val repository = FakeInviteRepository(clock()).apply {
            families = ApiResult.Success(listOf(ClaimedFamily("other", "Joined family", "MEMBER")))
        }
        val vm = InviteViewModel(repository, clock(), payload)
        advanceUntilIdle()
        assertEquals(InviteUiState.NotOwner, vm.state.value)
        assertEquals(emptyList<String>(), repository.created)
    }

    @Test
    fun serverRefusalShowsFailureAndRetryWorks() = runTest(dispatcher) {
        val repository = ownerRepository().apply { failure = ApiError.Unexpected(403, "FORBIDDEN") }
        val vm = InviteViewModel(repository, clock(), payload)
        advanceUntilIdle()
        assertEquals(InviteUiState.Failed(ApiError.Unexpected(403, "FORBIDDEN")), vm.state.value)
        repository.failure = null
        vm.generate()
        runCurrent()
        assertEquals("0123456789ABCD01", (vm.state.value as InviteUiState.Ready).token)
    }

    @Test
    fun inviteExpiredOnArrivalDoesNotLoopAndAsksToCheckTheClock() = runTest(dispatcher) {
        val repository = ownerRepository().apply { lifetimeSeconds = -5 }
        val vm = InviteViewModel(repository, clock(), payload)
        advanceUntilIdle()
        assertEquals(InviteUiState.ClockWrong, vm.state.value)
        assertEquals(1, repository.created.size)
    }

    @Test
    fun renderedQrDecodesBackToThePayload() {
        val link = payload.encode("0123456789ABCDEF")
        val matrix = qrMatrix(link)
        val scale = 4
        val quiet = 4 * scale
        val size = matrix.width * scale + 2 * quiet
        val pixels = IntArray(size * size) { 0xFFFFFFFF.toInt() }
        for (y in 0 until matrix.height * scale) for (x in 0 until matrix.width * scale) {
            if (matrix[x / scale, y / scale]) pixels[(y + quiet) * size + x + quiet] = 0xFF000000.toInt()
        }
        val bitmap = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(size, size, pixels)))
        assertEquals(link, QRCodeReader().decode(bitmap).text)
        assertEquals("0123456789ABCDEF", payload.decode(QRCodeReader().decode(bitmap).text))
    }

    @Test
    fun countdownFormatsAsMinutesAndSeconds() {
        assertEquals("15:00", formatCountdown(900))
        assertEquals("0:09", formatCountdown(9))
    }
}
