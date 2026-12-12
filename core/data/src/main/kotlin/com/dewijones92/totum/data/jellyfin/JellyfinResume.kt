package com.dewijones92.totum.data.jellyfin

import kotlinx.serialization.Serializable

@Serializable
public data class JellyfinProgress(
    val id: String,
    val positionMs: Long = 0,
    val durationMs: Long? = null,
    val played: Boolean = false,
    val atMs: Long = 0,
)

@Serializable
public data class JellyfinProgressList(val progress: List<JellyfinProgress> = emptyList())

public data class LocalResume(val positionMs: Long?, val atMs: Long?, val played: Boolean)

public sealed interface ResumeVerdict {
    public val reason: String

    public data class UseLocal(override val reason: String) : ResumeVerdict

    public data class AdoptRemote(val remote: JellyfinProgress, override val reason: String) : ResumeVerdict
}

public object JellyfinResume {
    public const val CLOSE_ENOUGH_MS: Long = 5_000

    public fun decide(local: LocalResume, remote: JellyfinProgress?): ResumeVerdict {
        if (remote == null) return ResumeVerdict.UseLocal("the Pi has no record of this item")
        val remoteHasSomething = remote.played || remote.positionMs > 0
        if (!remoteHasSomething) return ResumeVerdict.UseLocal("Jellyfin has it unplayed")
        val localAt = local.atMs ?: 0L
        val localHasSomething = local.played || (local.positionMs ?: 0L) > 0
        if (!localHasSomething) {
            return ResumeVerdict.AdoptRemote(remote, "this phone has nothing for it and Jellyfin has a position")
        }
        if (remote.atMs <= 0) return ResumeVerdict.UseLocal("Jellyfin gave no time for its position")
        val sameStory = local.played == remote.played &&
            kotlin.math.abs((local.positionMs ?: 0L) - remote.positionMs) < CLOSE_ENOUGH_MS
        return when {
            sameStory -> ResumeVerdict.UseLocal("both sides are within ${CLOSE_ENOUGH_MS / MS}s of each other")
            remote.atMs > localAt -> ResumeVerdict.AdoptRemote(
                remote,
                "Jellyfin's position is newer (${remote.atMs} against this phone's $localAt)",
            )
            else -> ResumeVerdict.UseLocal(
                "this phone's position is newer or the same age ($localAt against Jellyfin's ${remote.atMs})",
            )
        }
    }

    private const val MS = 1000L
}
