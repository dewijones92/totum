package com.dewijones92.totum.browser.app

import android.app.Application
import com.dewijones92.totum.browser.KidLockSays
import com.dewijones92.totum.diagnostics.installAndroidLogSink

class BrowserApp : Application() {
    internal var asksForTheKidLock: ((KidLockSays) -> Unit) -> Unit = AsksTotum(this)::kidLock
    internal val home: BrowserHome by lazy { BrowserHome(this) }

    override fun onCreate() {
        super.onCreate()
        installAndroidLogSink()
    }
}
