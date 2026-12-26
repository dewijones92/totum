package com.dewijones92.totum.support

import android.os.Looper
import android.util.Log
import android.view.View
import androidx.compose.runtime.snapshots.Snapshot
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** Scratch only: says who touches Compose from a thread other than main. */
@Suppress("DEPRECATION")
object OffMain {
    private const val TAG = "offmain"
    private val seen = ConcurrentHashMap<String, AtomicInteger>()

    @Volatile private var spinning = false

    fun watchApplies() {
        Snapshot.registerApplyObserver { _, _ ->
            if (Looper.myLooper() != Looper.getMainLooper()) {
                val thread = Thread.currentThread()
                say("APPLY", thread.name, thread.id, thread.stackTrace)
            }
        }
    }

    private fun say(what: String, name: String, id: Long, stack: Array<StackTraceElement>) {
        val frames = stack.map { it.toString() }.filterNot { "OffMain" in it || "getStackTrace" in it || "getThreadStackTrace" in it }
        val key = what + frames.joinToString()
        val times = seen.getOrPut(key) { AtomicInteger() }.incrementAndGet()
        if (times == 1) {
            Log.i(TAG, "$what NEW #${key.hashCode()} on $name ($id)")
            frames.take(60).forEach { Log.i(TAG, "    $it") }
        } else {
            Log.i(TAG, "$what again #${key.hashCode()} on $name ($id)")
        }
    }

    fun spin(view: View) {
        if (spinning) return
        spinning = true
        val owner = view.javaClass.getDeclaredField("snapshotObserver").apply { isAccessible = true }.get(view)!!
        val observer = owner.javaClass.getDeclaredField("observer").apply { isAccessible = true }.get(owner)!!
        val field = observer.javaClass.getDeclaredField("currentMapThreadId").apply { isAccessible = true }
        val main = Looper.getMainLooper().thread.id
        thread(isDaemon = true, name = "offmain-spin") {
            var known = threads()
            var looks = 0L
            var onMain = 0L
            var off = 0L
            Log.i(TAG, "SPIN started, main is $main")
            while (spinning) {
                looks++
                val id = field.getLong(observer)
                if (id == main) onMain++
                if (id != -1L && id != main) {
                    off++
                    val thread = known[id] ?: threads().also { known = it }[id]
                    say("OBSERVE", thread?.name ?: "gone", id, thread?.stackTrace ?: emptyArray())
                }
            }
            Log.i(TAG, "SPIN ended: looks=$looks onMain=$onMain OFF=$off")
        }
    }

    fun stop() {
        spinning = false
        Thread.sleep(200)
    }

    private fun threads(): Map<Long, Thread> {
        var group = Thread.currentThread().threadGroup!!
        while (group.parent != null) group = group.parent
        val all = arrayOfNulls<Thread>(500)
        val n = group.enumerate(all, true)
        return all.take(n).filterNotNull().associateBy { it.id }
    }
}
