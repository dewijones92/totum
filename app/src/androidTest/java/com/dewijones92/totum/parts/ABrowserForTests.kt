package com.dewijones92.totum.parts

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.dewijones92.totum.browser.BrowserApp
import com.dewijones92.totum.data.update.AppUpdateCheck
import com.dewijones92.totum.data.update.ReleaseLookup
import com.dewijones92.totum.data.update.ReleasedApp
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.ui.mainThreadScope
import com.dewijones92.totum.update.AppUpdateInstaller
import okhttp3.OkHttpClient

internal fun aBrowserCalled(packageName: String): BrowserApp {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val check = AppUpdateCheck("0", { ReleaseLookup.Unavailable("nobody is asked here") })
    val installer = AppUpdateInstaller(
        context,
        OkHttpClient(),
        Operations(),
        mainThreadScope(),
        check,
        ReleasedApp.TOTUM,
        packageName,
    )
    return BrowserApp(context, check, installer, packageName)
}
