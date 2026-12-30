package com.dewijones92.totum.domain

/** Who wanted a download. */
public enum class AskedBy {
    A_PERSON,
    THE_APP,

    /** A copy from the home server, or one for a trip: it keeps to Wi-Fi whatever the setting says. */
    FOR_WIFI,
}

/** How fast a download goes now, and how long it still takes. The time is null until the speed is steady. */
public data class DownloadPace(public val bytesPerSecond: Long, public val secondsLeft: Long?)

/** The next try, of how many before the long wait, and what stopped the last one. */
public data class TriesSoFar(public val attempt: Int, public val of: Int, public val lastFault: String)

/** What came of the captions of a copy. */
public enum class CopyCaptions {
    /** They are here, or it has none, or nothing is known of them. */
    SETTLED,

    /** They are being fetched, or the app went away before they were. */
    OWED,

    /** It has captions, or may have, and they could not be fetched. */
    MISSING,
}

/**
 * What is known about one download besides its state (ADR 346). It is the one source for every page, the notification
 * and the state dump. A fact nobody told is null and is not shown; it is never guessed.
 */
public data class DownloadFacts(
    public val askedBy: AskedBy? = null,
    public val beganAtMs: Long? = null,
    public val endedAtMs: Long? = null,
    public val soundOnly: Boolean? = null,
    public val came: WhatCame? = null,
    public val pace: DownloadPace? = null,
    public val tries: TriesSoFar? = null,
    public val wifiOnly: Boolean? = null,

    /** The largest height that was asked for, or null for the best there is. */
    public val mostHeight: Int? = null,

    public val captions: CopyCaptions = CopyCaptions.SETTLED,

    /** What is known of the older copy, which stays until this one has landed. */
    public val copyHeld: DownloadFacts? = null,
) {
    public val captionsMissing: Boolean get() = captions == CopyCaptions.MISSING

    /** The facts of the copy that is on the disk, or null when nothing is known of it. */
    public fun ofTheCopy(): DownloadFacts? = if (endedAtMs != null) this else copyHeld
}
