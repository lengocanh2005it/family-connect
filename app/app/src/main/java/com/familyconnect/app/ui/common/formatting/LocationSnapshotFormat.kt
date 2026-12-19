package com.familyconnect.app.ui.common.formatting

import com.familyconnect.app.api.chat.LocationSnapshotDto
import java.time.Instant

/** Above this radius a snapshot covers several streets, so no street is named for it. */
private const val LOW_ACCURACY_METERS = 100

internal val LocationSnapshotDto.isLowAccuracy: Boolean get() = accuracy > LOW_ACCURACY_METERS

internal fun LocationSnapshotDto.accuracyLabel(): String =
    "±%.0f m".format(accuracy) + if (isLowAccuracy) " · Low accuracy" else ""

internal fun LocationSnapshotDto.capturedLabel(): String = "Captured ${Instant.parse(capturedAt).toDisplayDateTime()}"

/** Only for when no place name is known. */
internal fun LocationSnapshotDto.coordinatesLabel(): String = "%.5f, %.5f".format(lat, lon)
