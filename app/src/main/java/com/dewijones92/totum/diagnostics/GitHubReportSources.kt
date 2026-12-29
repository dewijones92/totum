package com.dewijones92.totum.diagnostics

import android.os.Build
import com.dewijones92.totum.BuildConfig
import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.common.GitHubReport
import com.dewijones92.totum.common.HomeServerHosts
import com.dewijones92.totum.common.ReportRedactor
import com.dewijones92.totum.karaoke.KaraokeSettings

internal object GitHubReportSources {

    private const val MAX_EVENTS = 80

    fun facts(): List<Pair<String, String>> = listOf(
        GitHubReport.VERSION to
            "${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE}, commit ${BuildConfig.GIT_SHA}, " +
            "${BuildConfig.BUILD_TYPE})",
        "Device" to "${Build.MANUFACTURER} ${Build.MODEL}",
        "Android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        "ABIs" to Build.SUPPORTED_ABIS.joinToString(),
    )

    fun events(): List<String> = Breadcrumbs.snapshot().takeLast(MAX_EVENTS).map { entry ->
        "${Breadcrumbs.formatTime(entry.atEpochMs)} [${entry.tag}] ${entry.message}"
    }
}

internal fun knownHomeHosts(homeServerBase: String, builtInBase: String = BuildConfig.HOME_SERVER): List<String> =
    HomeServerHosts.allFor(listOf(homeServerBase, builtInBase))

internal fun reportSecrets(
    homeServerToken: String,
    prowlarrKey: String,
    karaoke: KaraokeSettings = KaraokeSettings(),
): List<String> = listOf(homeServerToken, prowlarrKey) + karaoke.secrets

internal fun reportRedactorFor(
    homeServerBase: String,
    homeServerToken: String,
    prowlarrKey: String,
    builtInBase: String = BuildConfig.HOME_SERVER,
    keepIdentifiers: Boolean = false,
    karaoke: KaraokeSettings = KaraokeSettings(),
    devices: Collection<String> = emptySet(),
): ReportRedactor = ReportRedactor(
    secrets = reportSecrets(homeServerToken, prowlarrKey, karaoke),
    hosts = knownHomeHosts(homeServerBase, builtInBase),
    keepIdentifiers = keepIdentifiers,
    names = karaoke.names + devices,
)
