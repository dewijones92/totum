package com.dewijones92.totum.domain

public sealed interface DownloadPhase {

    public data object Receiving : DownloadPhase

    /** The file is made from the sound that plays, and the rest of it comes as the player reads it (ADR 186). */
    public data object BehindThePlayer : DownloadPhase

    public data class WaitingForSlot(val ahead: Int, val sinceMs: Long) : DownloadPhase

    public data class LookingUp(val sinceMs: Long) : DownloadPhase

    public data class WaitingForSignal(val sinceMs: Long, val bytesKept: Long) : DownloadPhase

    public data class WaitingForWifi(val sinceMs: Long, val bytesKept: Long) : DownloadPhase

    public data class RetryingIn(
        val attempt: Int,
        val atMs: Long,
        val bytesKept: Long,
        val reason: String = "",
        val toldToWait: Boolean = false,
    ) : DownloadPhase
}

public val DownloadPhase.isPaused: Boolean
    get() = this is DownloadPhase.WaitingForSignal ||
        this is DownloadPhase.WaitingForWifi ||
        this is DownloadPhase.RetryingIn

public val DownloadPhase.isStarting: Boolean
    get() = this is DownloadPhase.WaitingForSlot || this is DownloadPhase.LookingUp

public val DownloadPhase.diagnosticName: String
    get() = when (this) {
        DownloadPhase.Receiving -> "receiving"
        DownloadPhase.BehindThePlayer -> "behind-the-player"
        is DownloadPhase.WaitingForSlot -> "waiting-for-slot($ahead ahead)"
        is DownloadPhase.LookingUp -> "looking-up"
        is DownloadPhase.WaitingForSignal -> "waiting-for-signal(${bytesKept}B kept)"
        is DownloadPhase.WaitingForWifi -> "waiting-for-wifi(${bytesKept}B kept)"
        is DownloadPhase.RetryingIn ->
            "${if (toldToWait) "told-to-wait" else "retry"}-$attempt-waiting(${bytesKept}B kept)"
    }
