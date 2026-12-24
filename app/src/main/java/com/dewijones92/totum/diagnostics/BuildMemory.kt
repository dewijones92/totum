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

    fun phone(): PhoneMemory

    /** Gives back the Java memory that nothing uses any more, which otherwise stays until the app asks for more. */
    fun clearRubbish()

    fun processorNanos(): Long
}

/** [lineBytes] is the amount under which Android calls memory low and begins to clear away apps nobody sees. */
internal data class PhoneMemory(val availableBytes: Long, val lineBytes: Long)

internal class AndroidBuildMemory(private val context: Context) : BuildMemory {
    override fun heapBytes(): Long = Runtime.getRuntime().run { totalMemory() - freeMemory() }

    override fun nativeBytes(): Long = Debug.getNativeHeapAllocatedSize()

    override fun allocatedBytes(): Long = Debug.getRuntimeStat("art.gc.bytes-allocated")?.toLongOrNull() ?: 0

    override fun phone(): PhoneMemory {
        val info = ActivityManager.MemoryInfo()
        context.getSystemService<ActivityManager>()?.getMemoryInfo(info)
        return PhoneMemory(info.availMem, info.threshold)
    }

    @Suppress("ExplicitGarbageCollectionCall")
    override fun clearRubbish() = Runtime.getRuntime().gc()

    override fun processorNanos(): Long = Debug.threadCpuTimeNanos()
}

/** Who a state is built for, which decides how full the phone may be. */
public enum class BuildFor {
    /** Somebody asked a moment ago and is waiting for it. */
    A_TAP,

    /** A report that a person wrote and sent, on a later try. */
    A_PERSONS_REPORT,

    /** A crash report, or anything else that nobody is waiting for. */
    THE_BACKGROUND,
}

/** How much memory the phone must have for a state to be built (ADR 269, which explains each number). */
internal object MemoryRule {
    const val BYTES_PER_MB = 1024L * 1024L
    const val A_BUILD_NEEDS = 64 * BYTES_PER_MB
    const val MOST_OF_OUR_OWN = 160 * BYTES_PER_MB
    private const val A_PERSONS_SHARE = 4
    private const val A_BACKGROUND_SHARE = 2

    /** A build that has begun gives way when the phone has less than this. */
    fun floor(who: BuildFor, phone: PhoneMemory): Long =
        phone.lineBytes / if (who == BuildFor.THE_BACKGROUND) A_BACKGROUND_SHARE else A_PERSONS_SHARE

    /** Enough for a whole build above the floor, and after one that had to stop, above Android's own line. */
    fun toBegin(who: BuildFor, phone: PhoneMemory, oneStoppedLately: Boolean): Long =
        A_BUILD_NEEDS + if (oneStoppedLately && who != BuildFor.A_TAP) phone.lineBytes else floor(who, phone)
}

internal class MemoryIsLow(message: String) : Exception(message)

/** The build itself has grown far past what one needs, so it is at fault and not the phone (finding 349). */
internal class BuildGrewTooBig(message: String) : Exception(message)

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
