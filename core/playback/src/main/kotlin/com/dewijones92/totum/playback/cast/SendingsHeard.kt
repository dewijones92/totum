package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.SendingText

/** What the playback service said about sending, as the app reads it. The same text is not read twice. */
internal class SendingsHeard {

    private var texts: List<String> = emptyList()
    private var read: List<Sending> = emptyList()

    fun take(now: List<String>) {
        if (now == texts) return
        texts = now
        read = now.mapNotNull(SendingText::read)
    }

    /** Before anything is known about the item, there may be only its device to tell about. */
    fun about(itemId: String): Sending? =
        read.firstOrNull { it.itemId == itemId } ?: read.firstOrNull { it.itemId == null }
}
