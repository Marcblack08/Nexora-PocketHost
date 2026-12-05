package com.nexora.pockethost

import android.app.ActivityManager
import android.content.Context
import android.os.BatteryManager
import android.os.Build

data class DeviceProfile(
    val lowRamDevice: Boolean,
    val processors: Int,
    val totalMemoryMb: Long,
    val availableMemoryMb: Long,
    val batteryPercent: Int?,
    val recommendedConnections: Int,
    val recommendedSites: Int
)

object DeviceProfileProvider {
    fun read(context: Context): DeviceProfile {
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memory = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(memory)
        val lowRam = activityManager.isLowRamDevice || memory.totalMem < 2L * 1024 * 1024 * 1024
        val battery = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val level = if (Build.VERSION.SDK_INT >= 21) battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 } else null
        val processors = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        return DeviceProfile(
            lowRamDevice = lowRam,
            processors = processors,
            totalMemoryMb = memory.totalMem / (1024 * 1024),
            availableMemoryMb = memory.availMem / (1024 * 1024),
            batteryPercent = level,
            recommendedConnections = if (lowRam) 2 else 4,
            recommendedSites = if (lowRam) 1 else 3
        )
    }
}