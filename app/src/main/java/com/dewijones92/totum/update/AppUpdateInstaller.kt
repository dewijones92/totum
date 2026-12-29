package com.dewijones92.totum.update

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.download.HttpDownloadStrategy
import com.dewijones92.totum.data.update.AppUpdateCheck
import com.dewijones92.totum.data.update.Release
import com.dewijones92.totum.data.update.ReleasedApp
import com.dewijones92.totum.data.update.SmallerUpdate
import com.dewijones92.totum.data.update.UpdateFiles
import com.dewijones92.totum.data.update.UpdateSize
import com.dewijones92.totum.operations.Operations
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient
import java.io.File

class AppUpdateInstaller(
    private val context: Context,
    client: OkHttpClient,
    operations: Operations,
    scope: CoroutineScope,
    check: AppUpdateCheck,
    app: ReleasedApp = ReleasedApp.TOTUM,
    packageName: String = context.packageName,
    notices: UpdateNews = UpdateNotices(context),
) {
    private val files = UpdateFiles(
        folder = { File(context.cacheDir, app.key).also { it.mkdirs() } },
        app = app,
        judge = ApkInspector(context, packageName)::inspect,
    )
    private val smaller = SmallerUpdate(client, { installedApkOf(context, packageName) }, HttpDownloadStrategy(client))
    private val fetcher = UpdateFetcher(check, files, smaller, operations, notices, scope)
    private val mutableSize = MutableStateFlow<UpdateSize?>(null)

    val state: StateFlow<UpdateInstall> = fetcher.state

    /** How much of the update has to be fetched. Null until that was asked, and when it comes whole. */
    val size: StateFlow<UpdateSize?> = mutableSize.asStateFlow()

    suspend fun askSizeOf(release: Release) {
        mutableSize.value = smaller.sizeOf(release)
    }

    fun start() = fetcher.start()

    fun cancel() = fetcher.cancel()

    fun install(from: Context): Boolean {
        val release = fetcher.releaseToInstall() ?: return false
        if (!context.packageManager.canRequestPackageInstalls()) {
            Diag.log(TAG, "install: Android has not yet allowed installs from Totum; opening that setting")
            fetcher.allowAskedFor(release)
            open(from, Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri()))
            return false
        }
        val file = files.apkOf(release)
        if (!file.isFile) {
            fetcher.fetchAgainBecauseGone(release)
            return false
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}$PROVIDER_SUFFIX", file)
        Diag.log(TAG, "install: handing ${file.name} (${file.length()}B) to Android's installer")
        return open(
            from,
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, APK_MIME)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
        )
    }

    fun diagnostics(): Map<String, String> = fetcher.diagnostics()

    private fun open(from: Context, intent: Intent): Boolean = runCatching {
        from.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure { Diag.warn(TAG, "install: nothing could open ${intent.action}", it) }.isSuccess

    companion object {
        const val PROVIDER_SUFFIX = ".updates"
        private const val TAG = "update"
        private const val APK_MIME = "application/vnd.android.package-archive"
    }
}
