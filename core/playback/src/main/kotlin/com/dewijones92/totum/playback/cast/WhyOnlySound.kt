package com.dewijones92.totum.playback.cast

/**
 * Why an item that has a picture goes to a device as sound. The app decides it and says it here, also when only the
 * reason changes and nothing is loaded again; the player's service hands it to the card, the log and a report.
 */
public object WhyOnlySound {
    private var now: OnlySound? = null
    private var listener: ((OnlySound?) -> Unit)? = null

    /** Null when the item goes out with its picture, or has none. */
    @Synchronized
    public fun tell(why: OnlySound?) {
        now = why
        listener?.invoke(why)
    }

    @Synchronized
    internal fun listen(to: ((OnlySound?) -> Unit)?) {
        listener = to
        to?.invoke(now)
    }
}
