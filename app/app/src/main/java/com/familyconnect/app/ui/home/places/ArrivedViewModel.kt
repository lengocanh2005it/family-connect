package com.familyconnect.app.ui.home.places

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.familyconnect.app.R
import com.familyconnect.app.api.location.SavedPlace
import com.familyconnect.app.core.arrived.ArrivedCommand
import com.familyconnect.app.core.arrived.ArrivedStore
import com.familyconnect.app.core.arrived.Arrival
import com.familyconnect.app.core.arrived.Arrivals
import com.familyconnect.app.ui.common.model.UiText
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

internal sealed interface ArrivedState {
    val arrivals: List<Arrival>
    data class Ready(override val arrivals: List<Arrival>) : ArrivedState

    /** Nothing is stored yet: the user decides whether the family may see the private [place] name. */
    data class ConfirmPrivate(override val arrivals: List<Arrival>, val place: SavedPlace) : ArrivedState
    data class NotStored(override val arrivals: List<Arrival>, val message: UiText) : ArrivedState
}

@HiltViewModel
internal class ArrivedViewModel(
    private val arrivals: Arrivals,
    private val clock: Clock,
    handle: SavedStateHandle,
    private val newCommandId: () -> String,
) : ViewModel() {
    @Inject constructor(arrivals: Arrivals, clock: Clock, handle: SavedStateHandle) :
        this(arrivals, clock, handle, ArrivedCommand::newId)

    private val familyId = checkNotNull(handle.get<String>("familyId"))
    private val confirming = MutableStateFlow<SavedPlace?>(null)
    private val notStored = MutableStateFlow(false)
    private var storing = false

    val state = combine(arrivals.arrivals(familyId), confirming, notStored) { items, place, failed ->
        when {
            place != null -> ArrivedState.ConfirmPrivate(items, place)
            failed -> ArrivedState.NotStored(items, UiText(R.string.arrived_not_saved))
            else -> ArrivedState.Ready(items)
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, ArrivedState.Ready(emptyList()))

    fun arrive(place: SavedPlace) = record(place, privateNameConfirmed = false)

    fun confirm() {
        val place = confirming.value ?: return
        confirming.value = null
        record(place, privateNameConfirmed = true)
    }

    fun cancel() {
        confirming.value = null
    }

    fun retry(id: String) {
        viewModelScope.launch { arrivals.retry(id) }
    }

    private fun record(place: SavedPlace, privateNameConfirmed: Boolean) {
        if (storing) return
        storing = true
        notStored.value = false
        viewModelScope.launch {
            var stored: String? = null
            try {
                if (!repeats(place)) {
                    val commandId = newCommandId()
                    when (arrivals.store(commandId, place, privateNameConfirmed)) {
                        ArrivedStore.STORED -> stored = commandId
                        ArrivedStore.NEEDS_CONFIRMATION -> confirming.value = place
                        ArrivedStore.NOT_STORED -> notStored.value = true
                    }
                }
            } finally {
                storing = false
            }
            stored?.let { arrivals.deliver(it) }
        }
    }

    /** A tap on a place whose Arrived is still on its way, or was made a moment ago, is the same arrival. */
    private suspend fun repeats(place: SavedPlace) = arrivals.arrivals(familyId).first().any {
        it.placeId == place.id && (it.isPending || clock.millis() - it.createdAtEpochMs < REPEAT_WINDOW_MS)
    }

    private companion object {
        const val REPEAT_WINDOW_MS = 60_000L
    }
}
