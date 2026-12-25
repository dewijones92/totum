package com.dewijones92.totum

import android.app.Activity
import android.app.Application
import android.os.Bundle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class ScreensShown : Application.ActivityLifecycleCallbacks {
    private var started = 0
    private val any = MutableStateFlow(false)
    val shown: StateFlow<Boolean> = any.asStateFlow()

    override fun onActivityStarted(activity: Activity) = count(1)
    override fun onActivityStopped(activity: Activity) = count(-1)

    fun count(change: Int) {
        started = (started + change).coerceAtLeast(0)
        any.value = started > 0
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}
