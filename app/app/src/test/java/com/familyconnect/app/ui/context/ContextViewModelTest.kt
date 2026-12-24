package com.familyconnect.app.ui.context

import app.cash.turbine.test
import com.familyconnect.app.core.location.AcquisitionConfig
import com.familyconnect.app.core.location.AcquisitionMode
import com.familyconnect.app.core.location.AcquisitionPlan
import com.familyconnect.app.core.location.AcquisitionReason
import com.familyconnect.app.core.location.AcquisitionStatus
import com.familyconnect.app.core.location.AdaptiveUpdatePolicy
import com.familyconnect.app.core.location.EventAction
import com.familyconnect.app.core.location.EventDecision
import com.familyconnect.app.core.location.EventReason
import com.familyconnect.app.core.location.EventUpdateConfig
import com.familyconnect.app.core.location.EventUpdateStatus
import com.familyconnect.app.core.location.MovementReason
import com.familyconnect.app.core.location.MovementState
import com.familyconnect.app.core.location.MovementStatus
import com.familyconnect.app.core.location.UpdateContext
import com.familyconnect.app.core.outbox.OutboxState
import com.familyconnect.app.R
import com.familyconnect.app.ui.common.model.UiText
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ContextViewModelTest {
    private val now = Instant.parse("2026-12-11T09:00:00Z")
    private val source = FakeContextSource()
    private val clock = Clock.fixed(now, ZoneOffset.UTC)

    @Before fun setUp() { Dispatchers.setMain(StandardTestDispatcher()) }
    @After fun tearDown() { Dispatchers.resetMain() }

    @Test fun movingWithGoodBatteryRecommendsFifteenSeconds() = runTest {
        source.data.value = active
        viewModel().uiState.test {
            assertEquals(ContextUiState.Loading(), awaitItem())
            val state = awaitItem() as ContextUiState.Content
            assertEquals("ACTIVE", state.shareStatus)
            assertEquals(60L, state.remainingSeconds)
            assertEquals(15L, state.recommended?.interval?.seconds)
            assertEquals("MOVING", state.recommended?.reason)
            assertEquals(30L, state.snapshot.share?.applied?.interval?.seconds)
        }
    }

    @Test fun lowBatteryOverridesMoving() = runTest {
        source.data.value = active.copy(updateContext = active.updateContext.copy(batteryPct = 14))
        viewModel().uiState.test {
            skipItems(1)
            val state = awaitItem() as ContextUiState.Content
            assertEquals(90L, state.recommended?.interval?.seconds)
            assertEquals("LOW_BATTERY", state.recommended?.reason)
        }
    }

    @Test fun offlineStateCountsQueuedAndSendingItems() = runTest {
        source.data.value = active.copy(online = true)
        viewModel().uiState.test {
            skipItems(2)
            source.data.value = active.copy(outboxCounts = mapOf(
                OutboxState.QUEUED to 3, OutboxState.SENDING to 1, OutboxState.FAILED to 2, OutboxState.SENT to 5,
            ))
            val state = awaitItem() as ContextUiState.Content
            assertEquals(false, state.snapshot.online)
            assertEquals(4, state.pendingCount)
            assertEquals(2, state.count(OutboxState.FAILED))
        }
    }

    @Test fun expiredAndOffSharesWithDeniedPermissionsHaveNoRecommendation() = runTest {
        source.data.value = active.copy(share = active.share?.copy(expiresAt = now))
        viewModel().uiState.test {
            skipItems(1)
            val expired = awaitItem() as ContextUiState.Content
            assertEquals("EXPIRED", expired.shareStatus)
            assertEquals(0L, expired.remainingSeconds)
            source.data.value = ContextSnapshot()
            val off = awaitItem() as ContextUiState.Content
            assertEquals("OFF", off.shareStatus)
            assertEquals(LocationPermission.DENIED, off.snapshot.foreground)
            assertTrue(off.missingPermissions)
            assertNull(off.recommended)
        }
    }

    @Test fun movementRowDataReachesTheUiState() = runTest {
        val movement = MovementStatus.Reading(MovementState.MOVING, MovementReason.SPEED_ABOVE_ENTER, 12_000L)
        source.data.value = active.copy(movement = movement, movementAgeSeconds = 3L)
        viewModel().uiState.test {
            skipItems(1)
            val state = awaitItem() as ContextUiState.Content
            assertEquals(movement, state.snapshot.movement)
            assertEquals(3L, state.snapshot.movementAgeSeconds)
        }
    }

    @Test fun eventStatusReachesTheUiStateAndReturnsToTheIntervalWhenAbsent() = runTest {
        val event = EventUpdateStatus(
            EventDecision(EventAction.HOLD, EventReason.MIN_SPACING),
            2,
            EventReason.MOVED,
            EventUpdateConfig(),
        )
        source.data.value = active.copy(share = active.share?.copy(event = event))
        viewModel().uiState.test {
            skipItems(1)
            val state = awaitItem() as ContextUiState.Content
            assertEquals(event, state.snapshot.share?.event)

            source.data.value = active
            val interval = awaitItem() as ContextUiState.Content
            assertNull(interval.snapshot.share?.event)
            assertEquals(30L, interval.snapshot.share?.applied?.interval?.seconds)
        }
    }

    @Test fun acquisitionReachesTheUiStateAndTheLogOnlyWhileObservationsAreUsed() = runTest {
        val event = EventUpdateStatus(
            EventDecision(EventAction.HOLD, EventReason.NO_CHANGE), 1, EventReason.MOVED, EventUpdateConfig(), 6, 5,
        )
        val paused = AcquisitionPlan(AcquisitionMode.PAUSED, AcquisitionReason.STATIONARY, null, 90_000L)
        val status = AcquisitionStatus(paused, 2, 18, 17, AcquisitionConfig())
        val interval = active.copy(acquisition = status, nextProbeSeconds = 40L)
        source.data.value = interval.copy(share = active.share?.copy(event = event))
        viewModel().uiState.test {
            skipItems(1)
            val state = awaitItem() as ContextUiState.Content
            assertEquals(status, state.acquisition)
            assertEquals(
                mapOf(
                    "acquisitionMode" to "PAUSED",
                    "acquisitionReason" to "STATIONARY",
                    "acquisitionIntervalSeconds" to null,
                    "acquisitionNextProbeSeconds" to 40L,
                    "acquisitionCadenceChanges" to 2,
                    "observationsReceived" to 18,
                    "observationsUsable" to 17,
                    "sendsTried" to 6,
                    "sendsConfirmed" to 5,
                ),
                state.acquisitionLog(),
            )

            source.data.value = interval
            val other = awaitItem() as ContextUiState.Content
            assertNull("the #47 interval is in use", other.acquisition)
            assertTrue(other.acquisitionLog().values.all { it == null })
        }
    }

    @Test fun locationChecksSayHowOftenOrWhenTheNextOneIs() {
        val moving = AcquisitionPlan(AcquisitionMode.MOVING, AcquisitionReason.MOVING, 15_000L)
        val paused = AcquisitionPlan(AcquisitionMode.PAUSED, AcquisitionReason.STATIONARY, null, 90_000L)
        assertEquals(UiText(R.string.context_every_seconds, 15), moving.valueText(null))
        assertEquals(UiText(R.string.context_paused_next, 40), paused.valueText(40L))
        assertEquals(UiText(R.string.context_paused), paused.valueText(null))
    }

    @Test fun retryKeepsContentAndRecoversFromReadFailure() = runTest {
        val vm = viewModel()
        vm.uiState.test {
            skipItems(1)
            assertEquals(ContextUiState.Empty, awaitItem())
            source.data.value = active
            val content = awaitItem() as ContextUiState.Content
            source.fail.value = true
            assertEquals(ContextUiState.Error(content), awaitItem())
            source.fail.value = false
            vm.refresh()
            assertEquals(ContextUiState.Loading(content), awaitItem())
            assertEquals(content, awaitItem())
        }
    }

    private val active = ContextSnapshot(
        share = ContextShare("12345678", now.plusSeconds(60), now.minusSeconds(5), AdaptiveUpdatePolicy().next(UpdateContext())),
        updateContext = UpdateContext(speedMps = 3f, batteryPct = 80, accuracyM = 12f),
    )

    private fun viewModel() = ContextViewModel(source, AdaptiveUpdatePolicy(), clock)

    private class FakeContextSource : ContextDataSource {
        val data = MutableStateFlow<ContextSnapshot?>(null)
        val fail = MutableStateFlow(false)
        override val snapshots = combine(data, fail) { snapshot, fail ->
            if (fail) throw IOException("Unavailable")
            snapshot
        }
    }
}
