package com.dewijones92.totum.ui.common

import androidx.annotation.StringRes
import com.dewijones92.totum.R
import com.dewijones92.totum.data.update.AppVersion
import com.dewijones92.totum.data.update.FetchReason
import com.dewijones92.totum.data.update.Release
import com.dewijones92.totum.data.update.UpdateSize
import com.dewijones92.totum.data.update.UpdateStatus
import com.dewijones92.totum.update.UpdateInstall

internal data class BannerLine(@param:StringRes val id: Int, val args: List<Any> = emptyList())

internal sealed interface BannerButton {
    data object Update : BannerButton
    data object Download : BannerButton
    data object Retry : BannerButton
    data object Cancel : BannerButton
    data object Elsewhere : BannerButton
    data class Get(val version: AppVersion) : BannerButton
    data class Install(val version: AppVersion) : BannerButton
}

/** Folded, the banner says [brief] beside the first of [buttons]. */
internal data class UpdateBannerSays(
    val lines: List<BannerLine>,
    val buttons: List<BannerButton>,
    val brief: BannerLine = lines.first(),
)

internal fun updateBannerSays(
    status: UpdateStatus.OutOfDate,
    install: UpdateInstall,
    canFetch: Boolean,
    size: UpdateSize? = null,
): UpdateBannerSays = when (install) {
    UpdateInstall.Idle -> UpdateBannerSays(
        listOfNotNull(
            line(R.string.out_of_date_detail, status.installed, status.latest.version),
            smallerLine(R.string.out_of_date_smaller, status, size.takeIf { canFetch }),
        ),
        if (canFetch) listOf(BannerButton.Download, BannerButton.Elsewhere) else listOf(BannerButton.Update),
        brief = smallerLine(R.string.out_of_date_smaller_brief, status, size.takeIf { canFetch })
            ?: line(R.string.out_of_date_title),
    )
    is UpdateInstall.Checking ->
        UpdateBannerSays(listOf(line(R.string.out_of_date_checking)), listOf(BannerButton.Cancel))
    is UpdateInstall.Downloading -> UpdateBannerSays(downloadingLines(install), listOf(BannerButton.Cancel))
    is UpdateInstall.Ready -> readySays(install, status.latest.takeIf { canFetch })
    is UpdateInstall.Refused -> brokenSays(
        line(R.string.out_of_date_refused_brief, install.release.version),
        line(R.string.out_of_date_refused, install.release.version, install.why),
        install.inHand,
        canFetch,
    )
    is UpdateInstall.Failed -> brokenSays(
        line(R.string.out_of_date_failed_brief, install.release.version),
        line(R.string.out_of_date_failed, install.release.version, install.why),
        install.inHand,
        canFetch,
    )
}

private fun smallerLine(@StringRes id: Int, status: UpdateStatus.OutOfDate, size: UpdateSize?): BannerLine? =
    size?.takeIf { it.version == status.latest.version }
        ?.let { line(id, it.version, inMegabytes(it.toFetch), inMegabytes(it.whole)) }

private fun inMegabytes(bytes: Long): Long = (bytes + BYTES_IN_MB - 1) / BYTES_IN_MB

private const val BYTES_IN_MB = 1_000_000L

private fun downloadingLines(install: UpdateInstall.Downloading): List<BannerLine> {
    val version = install.release.version
    return listOfNotNull(
        install.percent?.let { line(R.string.out_of_date_downloading_percent, version, it) }
            ?: line(R.string.out_of_date_downloading, version),
        when (install.reason) {
            FetchReason.NEWEST -> null
            FetchReason.NEWEST_KNOWN -> line(R.string.out_of_date_known_only)
            FetchReason.FINISHING -> line(R.string.out_of_date_finishing)
        },
    )
}

private fun readySays(install: UpdateInstall.Ready, latest: Release?): UpdateBannerSays {
    val here = install.release.version
    val newer = latest?.version?.takeIf { it > here }
    return UpdateBannerSays(
        listOfNotNull(
            line(R.string.out_of_date_ready, here),
            newer?.let { line(R.string.out_of_date_newer, it) },
            if (install.allowAsked) line(R.string.out_of_date_allow) else null,
        ),
        if (newer == null) {
            listOf(BannerButton.Install(here))
        } else {
            listOf(BannerButton.Get(newer), BannerButton.Install(here), BannerButton.Elsewhere)
        },
        brief = when {
            install.allowAsked -> line(R.string.out_of_date_allow)
            newer != null -> line(R.string.out_of_date_newer, newer)
            else -> line(R.string.out_of_date_ready_brief, here)
        },
    )
}

private fun brokenSays(
    brief: BannerLine,
    problem: BannerLine,
    inHand: Release?,
    canFetch: Boolean,
): UpdateBannerSays {
    val installInHand = inHand?.let { BannerButton.Install(it.version) }
    return UpdateBannerSays(
        listOfNotNull(problem, inHand?.let { line(R.string.out_of_date_in_hand, it.version) }),
        if (canFetch) {
            listOfNotNull(BannerButton.Retry, installInHand, BannerButton.Elsewhere)
        } else {
            listOfNotNull(BannerButton.Update, installInHand)
        },
        brief = brief,
    )
}

private fun line(@StringRes id: Int, vararg args: Any): BannerLine =
    BannerLine(id, args.map { if (it is AppVersion) it.toString() else it })
