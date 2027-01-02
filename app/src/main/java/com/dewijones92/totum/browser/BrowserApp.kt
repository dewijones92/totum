package com.dewijones92.totum.browser

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.net.OkHttpTextFetcher
import com.dewijones92.totum.data.update.AppUpdateCheck
import com.dewijones92.totum.data.update.GitHubLatestRelease
import com.dewijones92.totum.data.update.Release
import com.dewijones92.totum.data.update.ReleaseSource
import com.dewijones92.totum.data.update.ReleasedApp
import com.dewijones92.totum.data.update.UpdateStatus
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.sister.KidLockQuestion
import com.dewijones92.totum.update.AppUpdateInstaller
import com.dewijones92.totum.update.UpdateNotices
import com.dewijones92.totum.update.isFor
import kotlinx.coroutines.CoroutineScope
import okhttp3.OkHttpClient

class BrowserApp(
    private val context: Context,
    val check: AppUpdateCheck,
    val installer: AppUpdateInstaller,
    private val packageName: String = KidLockQuestion.BROWSER,
) {
    val installedVersion: String?
        get() = versionOf(context, packageName).takeUnless { it == NOT_INSTALLED }

    val isInstalled: Boolean get() = installedVersion != null

    private val looks = LooksForABrowser(check) { versionOf(context, packageName) }

    suspend fun look() = looks.look()

    fun newer(status: UpdateStatus): Release? =
        (status as? UpdateStatus.OutOfDate)?.latest?.takeIf { it.version.toString() != versionOf(context, packageName) }

    fun get(from: Context, newer: Release?) {
        if (installer.state.value.isFor(newer)) installer.install(from) else installer.start()
    }

    fun open(from: Context, by: String): Boolean {
        val launch = context.packageManager.getLaunchIntentForPackage(packageName)
        val answer = if (launch == null) "it is not installed" else "it opens"
        Diag.log("library", "dewidebug the browser was asked for by $by: $answer")
        if (launch == null) return false
        from.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }

    companion object {
        private const val NOT_INSTALLED = "0"

        fun forThisChip(
            context: Context,
            client: OkHttpClient,
            operations: Operations,
            scope: CoroutineScope,
        ): BrowserApp? {
            val app = ReleasedApp.browserFor(Build.SUPPORTED_ABIS.toList()) ?: return null
            val releases = GitHubLatestRelease(OkHttpTextFetcher(client), app = app)
            val check = AppUpdateCheck(ReleaseSource { releases.byTag(ReleasedApp.BROWSER_TAG) }) {
                versionOf(context, KidLockQuestion.BROWSER)
            }
            val installer = AppUpdateInstaller(
                context,
                client,
                operations,
                scope,
                check,
                app,
                KidLockQuestion.BROWSER,
                UpdateNotices(context, UpdateNotices.BROWSER_NOTICE, R.string.browser_notice_ready),
            )
            return BrowserApp(context, check, installer)
        }

        private fun versionOf(context: Context, packageName: String): String = try {
            context.packageManager.getPackageInfo(packageName, 0).versionName ?: NOT_INSTALLED
        } catch (_: PackageManager.NameNotFoundException) {
            NOT_INSTALLED
        }
    }
}
