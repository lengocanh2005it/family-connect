package com.familyconnect.app.ui.common.formatting

import com.familyconnect.app.R
import com.familyconnect.app.api.chat.LocationSnapshotDto
import com.familyconnect.app.ui.common.model.UiText
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import java.time.Instant
import java.util.Locale

/** Above this radius a snapshot covers several streets, so no street is named for it. */
private const val LOW_ACCURACY_METERS = 100

internal val LocationSnapshotDto.isLowAccuracy: Boolean get() = accuracy > LOW_ACCURACY_METERS

internal fun LocationSnapshotDto.accuracyLabel(): UiText =
    if (isLowAccuracy) UiText(R.string.accuracy_label_low, accuracy)
    else UiText(R.string.accuracy_label, accuracy)

@Composable
internal fun LocationSnapshotDto.capturedLabel(): UiText = capturedLabel(LocalConfiguration.current.locales[0])

internal fun LocationSnapshotDto.capturedLabel(locale: Locale): UiText =
    UiText(R.string.captured_at, Instant.parse(capturedAt).toDisplayDateTime(locale))

/** Only for when no place name is known. Coordinates keep a decimal point (Locale.US). */
internal fun LocationSnapshotDto.coordinatesLabel(): String =
    String.format(Locale.US, "%.5f, %.5f", lat, lon)
