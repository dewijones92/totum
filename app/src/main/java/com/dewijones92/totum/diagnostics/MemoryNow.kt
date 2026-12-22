package com.dewijones92.totum.diagnostics

import android.app.ActivityManager
import android.content.Context
import android.os.Debug
import androidx.core.content.getSystemService

private const val MB = 1024L * 1024L

internal fun memoryNow(context: Context): String {
    val info = ActivityManager.MemoryInfo()
    context.getSystemService<ActivityManager>()?.getMemoryInfo(info)
    val runtime = Runtime.getRuntime()
    val usedMb = (runtime.totalMemory() - runtime.freeMemory()) / MB
    return "heapUsed=${usedMb}MB heapMax=${runtime.maxMemory() / MB}MB " +
        "nativeHeap=${Debug.getNativeHeapAllocatedSize() / MB}MB " +
        "systemAvail=${info.availMem / MB}MB lowMemory=${info.lowMemory}"
}
