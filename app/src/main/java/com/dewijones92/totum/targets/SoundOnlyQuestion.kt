package com.dewijones92.totum.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.isKaraoke
import com.dewijones92.totum.domain.picture
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A film for a TV that gets only its sound from home is sent once the person has read that (ADR 332). */
class SoundOnlyQuestion {
    /** [startsAtOnce]: it is to play now, and not to wait in the queue. */
    class Ask internal constructor(
        val target: Target,
        val item: PlayableItem,
        val startsAtOnce: Boolean,
        internal val send: () -> Unit,
    )

    private val asking = MutableStateFlow<Ask?>(null)
    val ask: StateFlow<Ask?> = asking.asStateFlow()

    /** Runs [send] at once, or when the person has said that the sound is enough. */
    fun before(target: Target?, state: TargetState?, item: PlayableItem?, startsAtOnce: Boolean, send: () -> Unit) {
        if (target == null || item == null || state?.leavesOutThePictureOf(item) != true) return send()
        Diag.log("targets", "dewidebug ${item.item.id.value} has a picture, and ${target.id} gets only sound: asked")
        asking.value = Ask(target, item, startsAtOnce, send)
    }

    fun answer(ask: Ask, soundIsEnough: Boolean) {
        if (!asking.compareAndSet(ask, null)) return
        Diag.log("targets", "dewidebug only the sound of ${ask.item.item.id.value} is enough: $soundIsEnough")
        if (soundIsEnough) ask.send()
    }
}

/** A song counts as sound, and where the person chose to listen the picture is not missed. */
private fun TargetState.leavesOutThePictureOf(item: PlayableItem): Boolean =
    target.kind.hasPicture && !target.showsPictures && !sound.audioOnly && item.picture == Picture.YES &&
        (item.item.contentKind != MediaContentKind.MUSIC || item.item.isKaraoke)
