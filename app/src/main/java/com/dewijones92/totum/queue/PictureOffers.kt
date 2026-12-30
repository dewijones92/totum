package com.dewijones92.totum.queue

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.pictureForSwitching
import com.dewijones92.totum.domain.toldTitle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class PictureOffer(val item: PlayableItem, val atMs: Long)

class PictureOffers internal constructor(
    private val clock: () -> Long,
    private val rule: PictureRule,
    private val playsElsewhere: () -> Boolean,
) {
    private val _offer = MutableStateFlow<PictureOffer?>(null)
    val offer: StateFlow<PictureOffer?> = _offer.asStateFlow()

    internal fun startedAt(item: PlayableItem?) = item?.let { started(it, "a tap in the queue") }

    internal fun started(item: PlayableItem, how: String) {
        val id = item.item.id.value
        val picture = item.pictureForSwitching
        val now = rule.of(item.item)
        val refused = when {
            playsElsewhere() -> "it plays on a device, and the strip of that device offers it"
            !now.isSound -> "already watching"
            now.isOfTheItemItself -> "music, or its picture was given up on"
            picture != Picture.YES -> "picture=$picture"
            else -> null
        }
        if (refused != null) {
            if (_offer.value != null) dismiss("$how started $id, which gets no offer")
            Diag.log(TAG, "$how $id: no picture offered ($refused)")
            return
        }
        Diag.log(TAG, "$how $id: listening, so offering its picture: \"${item.item.toldTitle.take(TITLE_CHARS)}\"")
        _offer.value = PictureOffer(item, clock())
    }

    fun dismiss(offer: PictureOffer, why: String) {
        if (_offer.value != offer) {
            Diag.log(
                TAG,
                "an older picture offer for ${offer.item.item.id.value} would have closed ($why); the newer one stays"
            )
            return
        }
        dismiss(why)
    }

    fun dismiss(why: String) {
        val was = _offer.value ?: return
        Diag.log(TAG, "picture offer for ${was.item.item.id.value} closed: $why")
        _offer.value = null
    }

    private companion object {
        const val TAG = "listen"
        const val TITLE_CHARS = 60
    }
}
