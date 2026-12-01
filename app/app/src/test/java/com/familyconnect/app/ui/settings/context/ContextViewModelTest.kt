package com.familyconnect.app.ui.settings.context

import app.cash.turbine.test
import com.familyconnect.app.core.device.Connectivity
import com.familyconnect.app.core.device.ConnectivityMonitor
import com.familyconnect.app.core.device.LocationPermissionLevel
import com.familyconnect.app.core.device.LocationPermissionProvider
import com.familyconnect.app.core.device.LocationServicesMonitor
import com.familyconnect.app.core.location.FixedUpdatePolicy
import com.familyconnect.app.core.location.LastFix
import com.familyconnect.app.core.location.LastFixStore
import com.familyconnect.app.core.location.UpdateDecision
import com.familyconnect.app.core.location.ShareSendLog
import com.familyconnect.app.core.location.ShareSendMode
import com.familyconnect.app.core.location.ShareSendModeStore
import com.familyconnect.app.core.location.UpdateInputs
import com.familyconnect.app.core.location.UpdatePolicy
import com.familyconnect.app.model.Freshness
import com.familyconnect.app.model.MemberPin
import com.familyconnect.app.repository.familymaprepository.FamilyMapRepository
import java.io.IOException
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestWatcher
import org.junit.runner.Description

@OptIn(ExperimentalCoroutinesApi::class)
class ContextViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    @get:Rule val mainDispatcherRule = object : TestWatcher() {
        override fun starting(description: Description) { Dispatchers.setMain(dispatcher) }
        override fun finished(description: Description) { Dispatchers.resetMain() }
    }

    private val now = Instant.parse("2026-12-01T10:00:00Z")
    private val clock = object : Clock() {
        var instant = now
        override fun instant(): Instant = instant
        override fun getZone(): ZoneId = ZoneOffset.UTC
        override fun withZone(zone: ZoneId?): Clock = this
    }
    private val network = MutableStateFlow(Connectivity(online = true, airplaneMode = false))
    private val locationOn = MutableStateFlow(true)
    private var permissionLevel = LocationPermissionLevel.PRECISE
    private val lastFix = LastFixStore()
    private var members: () -> List<MemberPin> = { emptyList() }
    private val modeStore = MemoryModeStore()
    private val sendLog = ShareSendLog()

    // Synthetic coordinates only.
    private val self = MemberPin(
        userId = "u-self", displayName = "Self Name", latitude = 10.111111, longitude = 106.222222,
        accuracyMeters = 12f, receivedAt = now.minusSeconds(20), capturedAt = now.minusSeconds(22),
        freshness = Freshness.FRESH, isSelf = true,
    )
    private val other = MemberPin(
        userId = "u-other", displayName = "Other Name", latitude = 10.333333, longitude = 106.444444,
        receivedAt = now.minusSeconds(50), capturedAt = now.minusSeconds(51), freshness = Freshness.STALE,
    )
    private val stopped = MemberPin(
        userId = "u-off", displayName = "Off Name", receivedAt = now, capturedAt = now, freshness = Freshness.SHARING_OFF,
    )

    private fun viewModel(policy: UpdatePolicy = FixedUpdatePolicy) = ContextViewModel(
        permission = object : LocationPermissionProvider { override fun current() = permissionLevel },
        locationServices = object : LocationServicesMonitor { override val enabled = locationOn },
        connectivity = object : ConnectivityMonitor { override val state = network },
        lastFix = lastFix,
        battery = { 64 },
        familyMap = object : FamilyMapRepository { override suspend fun loadMembers() = members() },
        policy = policy,
        clock = clock,
        modeStore = modeStore,
        sendLog = sendLog,
    )

    private fun TestScope.subscribed(vm: ContextViewModel): () -> ContextSnapshot {
        backgroundScope.launch { vm.state.collect {} }
        runCurrent()
        return { (vm.state.value as ContextUiState.Content).snapshot }
    }

    @Test fun networkChangeUpdatesTheScreen() = runTest(dispatcher) {
        val vm = viewModel()
        vm.state.test {
            assertEquals(ContextUiState.Loading, awaitItem())
            runCurrent()
            assertTrue((expectMostRecentItem() as ContextUiState.Content).snapshot.connectivity.online)
            network.value = Connectivity(online = false, airplaneMode = true)
            runCurrent()
            val offline = (awaitItem() as ContextUiState.Content).snapshot.connectivity
            assertEquals(Connectivity(online = false, airplaneMode = true), offline)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test fun permissionAndLocationSettingAreReadAgain() = runTest(dispatcher) {
        val vm = viewModel()
        val snapshot = subscribed(vm)
        assertEquals(LocationPermissionLevel.PRECISE, snapshot().permission)
        permissionLevel = LocationPermissionLevel.APPROXIMATE
        vm.onResume()
        locationOn.value = false
        runCurrent()
        assertEquals(LocationPermissionLevel.APPROXIMATE, snapshot().permission)
        assertFalse(snapshot().locationServicesOn)
    }

    @Test fun lastFixAccuracyAndAgeComeFromTheRecordedFixAndTick() = runTest(dispatcher) {
        val vm = viewModel()
        val snapshot = subscribed(vm)
        assertNull(snapshot().lastFixAge)
        lastFix.record(LastFix(accuracyMeters = 8f, speedMps = null, capturedAt = now.minusSeconds(5), precise = true))
        runCurrent()
        assertEquals(8f, snapshot().lastFixAccuracyMeters)
        assertEquals(Duration.ofSeconds(5), snapshot().lastFixAge)
        clock.instant = now.plusSeconds(3)
        dispatcher.scheduler.advanceTimeBy(1_001)
        assertEquals(Duration.ofSeconds(8), snapshot().lastFixAge)
        assertEquals(64, snapshot().batteryPct)
    }

    @Test fun ownShareAndLatencyComeFromTheServer() = runTest(dispatcher) {
        members = { listOf(self, stopped) }
        val vm = viewModel()
        val snapshot = subscribed(vm)
        assertEquals(OwnShareState.Known(Freshness.FRESH, now.minusSeconds(20), accuracyLow = false), snapshot().ownShare)
        assertEquals(listOf(LatencyRow("You", Duration.ofSeconds(2), Duration.ofSeconds(20))), snapshot().latency)
    }

    // F28: the screen shows only the user's own data on their own device.
    @Test fun latencyNeverIncludesOtherMembersSamples() = runTest(dispatcher) {
        members = { listOf(other, self, stopped) }
        val vm = viewModel()
        val snapshot = subscribed(vm)
        assertEquals(listOf("You"), snapshot().latency.map { it.label })

        members = { listOf(other) }
        vm.refreshServer()
        runCurrent()
        assertEquals(emptyList<LatencyRow>(), snapshot().latency)
    }

    @Test fun serverFailureIsShownAndRefreshRecovers() = runTest(dispatcher) {
        members = { throw IOException("offline") }
        val vm = viewModel()
        val snapshot = subscribed(vm)
        assertTrue(snapshot().ownShare is OwnShareState.Unavailable)
        members = { listOf(self) }
        vm.refreshServer()
        runCurrent()
        assertTrue(snapshot().ownShare is OwnShareState.Known)
    }

    @Test fun intervalComesFromTheInjectedPolicy() = runTest(dispatcher) {
        lastFix.record(LastFix(accuracyMeters = 30f, speedMps = 2f, capturedAt = now, precise = true))
        var seen: UpdateInputs? = null
        val vm = viewModel { inputs -> seen = inputs; UpdateDecision(Duration.ofSeconds(90), "test") }
        val snapshot = subscribed(vm)
        assertEquals(Duration.ofSeconds(90), snapshot().update.interval)
        assertEquals(UpdateInputs(speedMps = 2f, batteryPct = 64, accuracyMeters = 30f), seen)
    }

    @Test fun fixedPolicyIsThirtySecondsWhateverTheContext() {
        listOf(UpdateInputs(null, null, null), UpdateInputs(30f, 5, 500f), UpdateInputs(0f, 100, 3f)).forEach {
            assertEquals(Duration.ofSeconds(30), FixedUpdatePolicy.next(it).interval)
        }
    }

    @Test fun copiedLogHasNoCoordinatesOrNames() = runTest(dispatcher) {
        members = { listOf(self, other) }
        lastFix.record(LastFix(accuracyMeters = 8f, speedMps = 1f, capturedAt = now, precise = true))
        val vm = viewModel()
        val json = subscribed(vm)().toLogJson()
        listOf("10.11", "106.22", "10.33", "106.44", "\"lat\"", "\"lon\"", "latitude", "longitude", "Self Name", "Other Name", "u-self")
            .forEach { assertFalse("log must not contain $it", json.contains(it)) }
        assertTrue(json.contains("\"serverFreshness\": \"FRESH\""))
        assertTrue(json.contains("\"intervalMs\": 30000"))
    }

    @Test fun adaptiveToggleIsSavedAndShown() = runTest(dispatcher) {
        val vm = viewModel()
        vm.state.test {
            assertEquals(ContextUiState.Loading, awaitItem())
            runCurrent()
            assertEquals(ShareSendMode.FIXED_INTERVAL, (expectMostRecentItem() as ContextUiState.Content).snapshot.sendMode)
            vm.setAdaptive(true)
            runCurrent()
            val snapshot = (expectMostRecentItem() as ContextUiState.Content).snapshot
            assertEquals(ShareSendMode.ADAPTIVE, snapshot.sendMode)
            assertTrue(snapshot.update.reason.startsWith("Adaptive"))
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(ShareSendMode.ADAPTIVE, modeStore.mode.value)
    }

    @Test fun runningShareShowsItsIntervalAndSendsAgainstTheBaseline() = runTest(dispatcher) {
        modeStore.mode.value = ShareSendMode.ADAPTIVE
        sendLog.observed("share-1", ShareSendMode.ADAPTIVE, Duration.ofMinutes(5), Duration.ofSeconds(90), "stationary")
        repeat(4) { sendLog.sent("share-1", ShareSendMode.ADAPTIVE, acknowledged = it != 0) }
        val snapshot = subscribed(viewModel())
        assertEquals(Duration.ofSeconds(90), snapshot().update.interval)
        assertEquals("stationary", snapshot().update.reason)
        assertEquals(3, snapshot().sendLog?.acknowledged)
        assertEquals(10L, snapshot().sendLog?.baselineSends)
        val json = snapshot().toLogJson()
        assertTrue(json.contains("\"baselineSends\": 10"))
        assertFalse("log must not contain the share id", json.contains("share-1"))
    }

    @Test fun aLogFromTheOtherModeIsNotShownAsTheIntervalInEffect() = runTest(dispatcher) {
        sendLog.observed("share-1", ShareSendMode.ADAPTIVE, Duration.ofMinutes(1), Duration.ofSeconds(90), "stationary")
        val snapshot = subscribed(viewModel())
        assertEquals(Duration.ofSeconds(30), snapshot().update.interval)
    }

    private class MemoryModeStore : ShareSendModeStore {
        override val mode = MutableStateFlow(ShareSendMode.FIXED_INTERVAL)
        override suspend fun set(mode: ShareSendMode) {
            this.mode.value = mode
        }
    }
}
