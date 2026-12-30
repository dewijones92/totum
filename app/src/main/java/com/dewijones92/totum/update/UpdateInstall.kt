package com.dewijones92.totum.update

import com.dewijones92.totum.data.update.FetchReason
import com.dewijones92.totum.data.update.Release

sealed interface UpdateInstall {
    val inHand: Release?

    data object Idle : UpdateInstall {
        override val inHand: Release? = null
    }

    data class Checking(override val inHand: Release? = null) : UpdateInstall

    data class Downloading(
        val release: Release,
        val percent: Int?,
        val reason: FetchReason = FetchReason.NEWEST,
        override val inHand: Release? = null,
    ) : UpdateInstall

    data class Ready(val release: Release, val allowAsked: Boolean = false) : UpdateInstall {
        override val inHand: Release get() = release
    }

    data class Refused(val release: Release, val why: String, override val inHand: Release? = null) : UpdateInstall

    data class Failed(
        val release: Release,
        val why: String,
        override val inHand: Release? = null,
        val isBeingReplaced: Boolean = false,
    ) : UpdateInstall
}

internal fun UpdateInstall.isFor(newest: Release?): Boolean =
    this is UpdateInstall.Ready && (newest == null || release.version == newest.version)

val UpdateInstall.summary: String
    get() = when (this) {
        UpdateInstall.Idle -> "idle"
        is UpdateInstall.Checking -> "asking GitHub for the newest release"
        is UpdateInstall.Downloading -> "downloading v${release.version} ${percent ?: "?"}% (${reason.words})"
        is UpdateInstall.Ready -> "ready v${release.version}" + if (allowAsked) " (allow-installs asked)" else ""
        is UpdateInstall.Refused -> "refused v${release.version}: $why"
        is UpdateInstall.Failed -> "failed v${release.version}: $why"
    } + inHand?.takeIf { this !is UpdateInstall.Ready }?.let { " [v${it.version} in hand]" }.orEmpty()
