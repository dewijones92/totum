package com.dewijones92.totum.browser

import com.dewijones92.totum.data.update.AppUpdateCheck

internal class LooksForABrowser(private val check: AppUpdateCheck, private val installed: () -> String) {
    private var lookedWith: String? = null

    suspend fun look() {
        val now = installed()
        if (now == lookedWith) return check.checkAtTheFront()
        check.checkNow("the browser's tile, first look with $now installed")
        lookedWith = now
    }
}
