package com.dewijones92.totum.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.queue.QueueNotice
import com.dewijones92.totum.queue.ReachedOn
import com.dewijones92.totum.queue.SentTo
import com.dewijones92.totum.queue.StartOrigins

class StartsFromDevices(private val reached: (String, Long) -> ReachedOn?) : StartOrigins {

    @Volatile
    var tell: (QueueNotice.CarriedOn) -> Unit = {}

    @Volatile
    private var startingId: String? = null

    override fun starting(id: MediaItemId) {
        startingId = id.value
    }

    fun startsElsewhere(id: MediaItemId) {
        if (startingId == id.value) startingId = null
    }

    override fun of(id: MediaItemId, atMs: Long): ReachedOn? = reached(id.value, atMs)

    fun startsAt(id: String, atMs: Long?) {
        if (startingId != id) return
        startingId = null
        atMs?.let { at -> reached(id, at)?.let { say(it, at) } }
    }

    fun sent(from: ReachedOn?, atMs: Long, to: SentTo) {
        from?.let { say(it.copy(playsOn = to), atMs) }
    }

    private fun say(from: ReachedOn, atMs: Long) {
        Diag.log(
            "targets",
            "dewidebug device-place: ${from.itemId} starts at ${atMs}ms, reached on ${from.device}, saying so " +
                "[on=${from.playsOn?.id ?: "this phone"} the phone's own place=${from.insteadMs}ms]",
        )
        tell(QueueNotice.CarriedOn(atMs, from))
    }
}
