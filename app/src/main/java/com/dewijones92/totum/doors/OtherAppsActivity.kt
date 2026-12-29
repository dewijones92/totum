package com.dewijones92.totum.doors

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.Diag

class OtherAppsActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val reopened = (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0
        if (savedInstanceState == null && !reopened) {
            val asker = whoAsks()
            (application as TotumApplication).container.appDoors.answer(this, intent, asker)
        } else {
            Diag.log(DoorKeeper.TAG, "dewidebug an old knock came again, reopened=$reopened; ignored")
        }
        finish()
    }

    private fun whoAsks(): Asker? {
        runCatching {
            intent.removeExtra(Intent.EXTRA_REFERRER)
            intent.removeExtra(Intent.EXTRA_REFERRER_NAME)
        }.onFailure {
            Diag.warn(DoorKeeper.TAG, "dewidebug what came with a knock cannot be read, so nobody is named", it)
            return null
        }
        val app = referrer?.takeIf { it.scheme == ANDROID_APP }?.host ?: return null
        val name = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(app, 0)) }
        return Asker(app, name.getOrNull()?.toString().oneLine(LONGEST_NAME).ifEmpty { null })
    }

    private companion object {
        const val ANDROID_APP = "android-app"
    }
}
