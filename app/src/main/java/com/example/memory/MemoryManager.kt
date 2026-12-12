package com.example.memory

import android.app.ActivityManager
import android.content.Context
import android.os.Debug

data class MemorySnapshot(
    val totalRamMb: Long,
    val availableRamMb: Long,
    val nativeHeapMb: Long,
    val jvmUsedMb: Long,
    val isLowRamDevice: Boolean,
    val isSystemLowMemory: Boolean,
    val recommendedOrtThreads: Int,
)

class MemoryManager(private val context: Context) {

    fun captureSnapshot(): MemorySnapshot {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)

        val totalMb = (memInfo.totalMem / (1024L * 1024L)).coerceAtLeast(1L)
        val availMb = (memInfo.availMem / (1024L * 1024L)).coerceAtLeast(0L)
        val nativeMb = Debug.getNativeHeapAllocatedSize() / (1024L * 1024L)
        val runtime = Runtime.getRuntime()
        val jvmUsedMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024L * 1024L)
        val isLowRam = am?.isLowRamDevice == true || totalMb <= 2560L

        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val threads = if (isLowRam || memInfo.lowMemory) 1 else minOf(2, cores)

        return MemorySnapshot(
            totalRamMb = totalMb,
            availableRamMb = availMb,
            nativeHeapMb = nativeMb,
            jvmUsedMb = jvmUsedMb,
            isLowRamDevice = isLowRam,
            isSystemLowMemory = memInfo.lowMemory,
            recommendedOrtThreads = threads,
        )
    }

    fun recommendedOrtThreads(): Int = captureSnapshot().recommendedOrtThreads
}
