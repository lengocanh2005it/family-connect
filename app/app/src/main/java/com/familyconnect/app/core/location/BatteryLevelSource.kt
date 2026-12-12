package com.familyconnect.app.core.location

import android.content.Context
import android.os.BatteryManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

internal fun interface BatteryLevelSource {
    fun percent(): Int?
}

internal class AndroidBatteryLevelSource @Inject constructor(
    @ApplicationContext private val context: Context,
) : BatteryLevelSource {
    override fun percent(): Int? = context.getSystemService(BatteryManager::class.java)
        ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        ?.takeIf { it in 0..100 }
}
