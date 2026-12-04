package com.dewijones92.totum.domain

public sealed interface DownloadPhase {

    public data object Receiving : DownloadPhase

    public data class WaitingForSlot(val ahead: Int, val sinceMs: Long) : DownloadPhase

    public data class LookingUp(val sinceMs: Long) : DownloadPhase

    public data class WaitingForSignal(val sinceMs: Long, val bytesKept: Long) : DownloadPhase

    public data class WaitingForWifi(val sinceMs: Long, val bytesKept: Long) : DownloadPhase

    public data class RetryingIn(
        val attempt: Int,
        val atMs: Long,
        val bytesKept: Long,
        val reason: String = "",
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
        is DownloadPhase.WaitingForSlot -> "waiting-for-slot($ahead ahead)"
        is DownloadPhase.LookingUp -> "looking-up"
        is DownloadPhase.WaitingForSignal -> "waiting-for-signal(${bytesKept}B kept)"
        is DownloadPhase.WaitingForWifi -> "waiting-for-wifi(${bytesKept}B kept)"
        is DownloadPhase.RetryingIn -> "retry-$attempt-waiting(${bytesKept}B kept)"
    }
