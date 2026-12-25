package com.dewijones92.totum.support

import android.app.Activity
import android.app.Application
import android.os.Bundle

class ActivityWatch(private val of: Class<out Activity>) : Application.ActivityLifecycleCallbacks {

    @Volatile
    var created = 0
        private set

    @Volatile
    var destroyed = 0
        private set

    @Volatile
    var inFront = false
        private set

    @Volatile
    var task = 0
        private set

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
        if (!of.isInstance(activity)) return
        created++
        task = activity.taskId
    }

    override fun onActivityStarted(activity: Activity) = Unit

    override fun onActivityResumed(activity: Activity) {
        if (of.isInstance(activity)) inFront = true
    }

    override fun onActivityPaused(activity: Activity) {
        if (of.isInstance(activity)) inFront = false
    }

    override fun onActivityStopped(activity: Activity) = Unit

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

    override fun onActivityDestroyed(activity: Activity) {
        if (of.isInstance(activity)) destroyed++
    }
}
