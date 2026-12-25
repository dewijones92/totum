package com.dewijones92.totum.reminders.kit

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.core.content.edit
import com.dewijones92.totum.common.Diag
import java.lang.ref.WeakReference

object OverAPin {
    private class Wanted(val intent: Intent, val tag: String, val still: () -> Boolean) {
        var refused = false
    }

    private val handler = Handler(Looper.getMainLooper())
    private val wanted = linkedMapOf<String, Wanted>()
    private val open = mutableListOf<WeakReference<Activity>>()
    private var front: WeakReference<Activity>? = null
    private var frontWasPinned = false
    private var frontIsUp = false
    private var counts: PinCounts? = null

    internal val theRealAnswer: (Context) -> Int = {
        it.getSystemService(ActivityManager::class.java).lockTaskModeState
    }
    internal var askAndroid = theRealAnswer

    private val look = object : Runnable {
        override fun run() = synchronized(OverAPin) {
            val up = front?.get()?.takeIf { frontIsUp && !it.isDestroyed }
            if (up != null && wanted.values.any { it.still() }) {
                bringWhatIsMissing(up)
                handler.postDelayed(this, LOOKS_EVERY_MS)
            }
            Unit
        }
    }

    fun watch(application: Application) {
        counts = PinCounts(application)
        application.registerActivityLifecycleCallbacks(Screens)
    }

    fun pinned(context: Context): Boolean =
        runCatching { askAndroid(context) != ActivityManager.LOCK_TASK_MODE_NONE }.getOrDefault(false)

    @Synchronized
    fun open(context: Context, page: String, tag: String, intent: Intent, still: () -> Boolean): Boolean = runCatching {
        val asked = Wanted(intent, tag, still)
        wanted[page] = asked
        handler.removeCallbacks(look)
        handler.postDelayed(look, LOOKS_EVERY_MS)
        if (!pinned(context)) return@runCatching false
        asked.refused = true
        counts?.count("$page.whilePinned")
        val from = front?.get()?.takeIf { frontWasPinned && !it.isDestroyed }
        Diag.log(
            tag,
            "dewidebug $page while an app is pinned: Android refuses it a task of its own; " +
                (from?.let { "opening it inside ours, from ${it.name}" } ?: "no screen of ours is in the pinned task"),
        )
        from?.let { launch(page, it) }
        handler.postDelayed({ sayIfItNeverCame(page) }, COMES_WITHIN_MS)
        from != null
    }.getOrElse {
        Diag.warn(tag, "dewidebug $page: looking for a pin failed, so it opens the ordinary way", it)
        false
    }

    @Synchronized
    fun over(page: String) {
        wanted.remove(page)
    }

    fun openedInside(activity: Activity): Boolean = activity.intent.getBooleanExtra(INSIDE, false)

    fun diagnostics(context: Context): Map<String, String> = buildMap {
        put("overAPin.pinnedNow", pinned(context).toString())
        PinCounts(context).all.forEach { (what, times) -> put("overAPin.$what", times.toString()) }
    }

    private fun launch(page: String, from: Activity) {
        val asked = wanted[page] ?: return
        val inside = Intent(asked.intent)
            .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
            .putExtra(INSIDE, true)
        runCatching { from.startActivity(inside) }
            .onFailure { Diag.warn(asked.tag, "dewidebug $page could not be opened inside the pinned task", it) }
    }

    private fun reachable(asked: Wanted, task: Int?) = open.any { ref ->
        ref.get()?.let {
            !it.isFinishing && it.componentName == asked.intent.component && (task == null || it.taskId == task)
        } == true
    }

    @Synchronized
    private fun bringWhatIsMissing(cameUp: Activity) {
        if (cameUp.isFinishing || wanted.values.any { it.intent.component == cameUp.componentName }) return
        val pinnedHere = pinned(cameUp)
        wanted.filterValues { asked ->
            (pinnedHere || asked.refused) && asked.still() && !reachable(asked, cameUp.taskId.takeIf { pinnedHere })
        }.forEach { (page, asked) ->
            if (!asked.refused) counts?.count("$page.whilePinned")
            asked.refused = true
            Diag.log(asked.tag, "dewidebug $page is still needed and ${cameUp.name} is in front: opening it there")
            launch(page, cameUp)
        }
    }

    @Synchronized
    private fun sayIfItNeverCame(page: String) {
        val asked = wanted[page] ?: return
        if (!asked.still() || reachable(asked, task = null)) return
        counts?.count("$page.notShown")
        Diag.warn(
            asked.tag,
            "dewidebug $page is not on the screen after ${COMES_WITHIN_MS}ms; it opens when a screen of ours comes up",
        )
    }

    private object Screens : Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = synchronized(OverAPin) {
            open.removeAll { it.get() == null }
            open += WeakReference(activity)
            if (savedInstanceState == null && openedInside(activity)) sayItCame(activity)
        }

        override fun onActivityStarted(activity: Activity) = bringWhatIsMissing(activity)

        override fun onActivityResumed(activity: Activity) = synchronized(OverAPin) {
            front = WeakReference(activity)
            frontWasPinned = true
            frontIsUp = true
            handler.removeCallbacks(look)
            if (wanted.isNotEmpty()) handler.postDelayed(look, LOOKS_EVERY_MS)
            Unit
        }

        override fun onActivityPaused(activity: Activity) = synchronized(OverAPin) {
            if (front?.get() === activity) {
                frontWasPinned = pinned(activity)
                frontIsUp = false
            }
        }

        override fun onActivityStopped(activity: Activity) = Unit

        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

        override fun onActivityDestroyed(activity: Activity) = synchronized(OverAPin) {
            open.removeAll { it.get().let { held -> held == null || held === activity } }
            Unit
        }

        private fun sayItCame(activity: Activity) {
            val (page, asked) = wanted.entries.firstOrNull { it.value.intent.component == activity.componentName }
                ?: return
            counts?.count("$page.shownInside")
            Diag.log(asked.tag, "dewidebug $page shown inside the pinned task, which stays pinned")
        }
    }

    private val Activity.name: String get() = componentName.shortClassName

    private const val INSIDE = "totum.insideAPinnedTask"
    private const val COMES_WITHIN_MS = 5_000L
    private const val LOOKS_EVERY_MS = 1_000L
}

private class PinCounts(context: Context) {
    private val kept = context.getSharedPreferences("totum_over_a_pin", Context.MODE_PRIVATE)
    val all: Map<String, *> get() = kept.all.toSortedMap()

    fun count(what: String) = kept.edit { putInt(what, kept.getInt(what, 0) + 1) }
}
