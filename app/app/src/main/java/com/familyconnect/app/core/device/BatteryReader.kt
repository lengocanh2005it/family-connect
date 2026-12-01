package com.familyconnect.app.core.device

import android.content.Context
import android.os.BatteryManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/** Battery level 0–100, or null when the device does not report it. Needs no permission (F25). */
internal fun interface BatteryReader {
    fun levelPct(): Int?
}

internal class AndroidBatteryReader @Inject constructor(
    @ApplicationContext private val context: Context,
) : BatteryReader {
    override fun levelPct(): Int? = context.getSystemService(BatteryManager::class.java)
        ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        ?.takeIf { it in 0..100 }
}
