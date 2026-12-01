package com.familyconnect.app.core.location

import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What the Context screen needs to know about the last fix. Deliberately holds no coordinates. */
internal data class LastFix(
    val accuracyMeters: Float?,
    val speedMps: Float?,
    val capturedAt: Instant,
    val precise: Boolean,
)

/** The last fix this process obtained, recorded by [FusedLocationSource]. In memory only. */
@Singleton
internal class LastFixStore @Inject constructor() {
    private val _fix = MutableStateFlow<LastFix?>(null)
    val fix: StateFlow<LastFix?> = _fix.asStateFlow()

    fun record(fix: LastFix) {
        _fix.value = fix
    }
}
