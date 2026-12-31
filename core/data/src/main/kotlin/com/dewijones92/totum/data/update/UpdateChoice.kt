package com.dewijones92.totum.data.update

/** [bytes] are on the disk, and [fetched] of [toFetch] came from the server: pieces are mostly copied from the app. */
public data class HeldUpdate(
    val release: Release,
    val bytes: Long,
    val whole: Boolean,
    val fetched: Long = bytes,
    val toFetch: Long? = release.apk?.sizeBytes,
) {
    public val halfHere: Boolean
        get() = whole || toFetch?.let { fetched > 0 && fetched * 2 >= it } ?: false

    override fun toString(): String =
        "v${release.version} ${if (whole) "whole" else "part"} ${bytes}B of ${release.apk?.sizeBytes ?: "?"}B" +
            if (fetched == bytes) "" else ", ${fetched}B of ${toFetch}B fetched"
}

public enum class FetchReason(public val words: String) {
    NEWEST("GitHub just named it as the newest"),
    NEWEST_KNOWN("GitHub did not answer, so the newest one already known"),
    FINISHING("at least half of it is already here, so it is finished before the newest"),
}

public data class UpdateChoice(val release: Release, val reason: FetchReason)

public fun chooseUpdate(
    installed: AppVersion,
    newest: Release,
    answered: Boolean,
    held: List<HeldUpdate>,
    inHand: AppVersion?,
): UpdateChoice {
    val have = inHand?.let { maxOf(it, installed) } ?: installed
    val toFinish = held
        .filterNot { newest.app.isReplacedInPlace }
        .filter { it.halfHere && it.release.version > have && it.release.version < newest.version }
        .maxByOrNull { it.release.version }
    return when {
        toFinish != null -> UpdateChoice(toFinish.release, FetchReason.FINISHING)
        answered -> UpdateChoice(newest, FetchReason.NEWEST)
        else -> UpdateChoice(newest, FetchReason.NEWEST_KNOWN)
    }
}

public fun saysTheFileIsGone(failure: String): Boolean = failure in GONE

private val GONE = setOf("HTTP 404", "HTTP 410")
