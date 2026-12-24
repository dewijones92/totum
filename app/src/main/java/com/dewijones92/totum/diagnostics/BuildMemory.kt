package com.dewijones92.totum.diagnostics

import android.app.ActivityManager
import android.content.Context
import android.os.Debug
import android.os.Process
import androidx.core.content.getSystemService
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** What a big build has to know about the phone it runs on. */
internal interface BuildMemory {
    fun heapBytes(): Long

    fun nativeBytes(): Long

    /** All the Java memory the app has asked for since it started, given back or not. */
    fun allocatedBytes(): Long

    fun isLow(): Boolean

    fun processorNanos(): Long
}

internal class AndroidBuildMemory(private val context: Context) : BuildMemory {
    override fun heapBytes(): Long = Runtime.getRuntime().run { totalMemory() - freeMemory() }

    override fun nativeBytes(): Long = Debug.getNativeHeapAllocatedSize()

    override fun allocatedBytes(): Long = Debug.getRuntimeStat("art.gc.bytes-allocated")?.toLongOrNull() ?: 0

    override fun isLow(): Boolean {
        val info = ActivityManager.MemoryInfo()
        context.getSystemService<ActivityManager>()?.getMemoryInfo(info)
        return info.lowMemory
    }

    override fun processorNanos(): Long = Debug.threadCpuTimeNanos()
}

internal class MemoryIsLow(message: String) : Exception(message)

/** One thread, gone when it is idle, that everything the person is looking at or listening to goes ahead of. */
internal val quietWork: CoroutineDispatcher by lazy {
    ThreadPoolExecutor(1, 1, QUIET_THREAD_IDLE_S, TimeUnit.SECONDS, LinkedBlockingQueue()) { work ->
        Thread(
            {
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                work.run()
            },
            "quiet-work",
        )
    }.apply { allowCoreThreadTimeOut(true) }.asCoroutineDispatcher()
}

private const val QUIET_THREAD_IDLE_S = 60L
