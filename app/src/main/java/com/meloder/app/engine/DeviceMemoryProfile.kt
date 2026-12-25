package com.meloder.app.engine

import android.app.ActivityManager
import android.content.Context

object DeviceMemoryProfile {
    const val LOW_RAM_THRESHOLD_BYTES: Long = 3L * 1024L * 1024L * 1024L // 3 GiB
    const val STREAM_BUFFER_SIZE: Int = 16 * 1024 // 16 KiB fixed streaming buffer

    fun isLowRam(context: Context): Boolean {
        val am = context.applicationContext
            .getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            ?: return false
        if (am.isLowRamDevice) return true
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)
        return memInfo.totalMem in 1L..LOW_RAM_THRESHOLD_BYTES
    }

    fun effectiveMaxConcurrency(requested: Int, isLowRam: Boolean): Int =
        if (isLowRam) 1 else requested.coerceIn(1, 3)

    fun gifMaxWidth(requestedWidth: Int, isLowRam: Boolean): Int =
        if (isLowRam) {
            requestedWidth.coerceIn(120, 360)
        } else {
            requestedWidth.coerceIn(120, 480)
        }
}
