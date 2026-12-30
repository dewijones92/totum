package com.dewijones92.totum.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.queue.QueueGroup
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

/** All that was chosen to play, which this phone can play itself instead. */
class PhoneRun(val items: List<PlayableItem>, val start: PlayableItem, val group: QueueGroup?)

/**
 * A film for a TV that gets only its sound from home is sent once the person has read that (ADR 332). What is not to
 * play at once, or was chosen where no question can be shown, is sent, and [tell] says so.
 */
class SoundOnlyQuestion(private val tell: (Target) -> Unit = {}) {
    /** [run] is null where the phone plays it already, from its own queue. */
    class Ask internal constructor(
        val target: Target,
        val start: PlayableItem,
        val run: PhoneRun?,
        internal val send: () -> Unit,
    )

    private val asking = MutableStateFlow<Ask?>(null)
    val ask: StateFlow<Ask?> = asking.asStateFlow()

    /** Whether the page that shows the question is on the screen. */
    @Volatile var isSeen: Boolean = false

    /** What is to play at once, with [run] or from the phone's own queue. */
    fun beforePlaying(
        state: TargetState?,
        items: List<PlayableItem>,
        start: PlayableItem,
        run: PhoneRun?,
        send: () -> Unit,
    ) {
        drop("something newer is to play")
        val film = state?.filmIn(items)
        when {
            film == null -> send()
            !isSeen -> sendAndTell(state, film, send)
            else -> {
                Diag.log("targets", "dewidebug ${film.named} is a film, and ${state.target.id} gets only sound: asked")
                asking.value = Ask(state.target, start, run, send)
            }
        }
    }

    /** What waits in the queue is sent without a question. */
    fun beforeQueueing(state: TargetState?, items: List<PlayableItem>, send: () -> Unit) {
        val film = state?.filmIn(items)
        if (film == null) send() else sendAndTell(state, film, send)
    }

    private fun sendAndTell(state: TargetState, film: PlayableItem, send: () -> Unit) {
        Diag.log("targets", "dewidebug only the sound of ${film.named} goes to ${state.target.id}, told [seen=$isSeen]")
        send()
        tell(state.target)
    }

    private fun drop(why: String) {
        val old = asking.value ?: return
        if (asking.compareAndSet(old, null)) {
            Diag.log("targets", "dewidebug ${old.start.named} was not answered and is not sent: $why")
        }
    }

    fun answer(ask: Ask, soundIsEnough: Boolean) {
        if (!asking.compareAndSet(ask, null)) return
        Diag.log("targets", "dewidebug only the sound of ${ask.start.named} is enough: $soundIsEnough")
        if (soundIsEnough) ask.send()
    }
}

private val PlayableItem.named: String get() = item.id.value

/** The first of [items] whose picture is missed there. */
private fun TargetState.filmIn(items: List<PlayableItem>): PlayableItem? =
    items.firstOrNull { leavesOutThePictureOf(it) }

/** A song counts as sound, and where the person chose to listen the picture is not missed. */
private fun TargetState.leavesOutThePictureOf(item: PlayableItem): Boolean =
    target.kind.hasPicture && !target.showsPictures && !sound.audioOnly && item.picture == Picture.YES &&
        (item.item.contentKind != MediaContentKind.MUSIC || item.item.isKaraoke)
