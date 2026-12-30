package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.data.sponsorblock.SegmentLookup
import com.dewijones92.totum.data.targets.KeepAwake
import com.dewijones92.totum.data.targets.NoCaptions
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetPlays
import com.dewijones92.totum.data.targets.TargetPower
import com.dewijones92.totum.data.targets.TargetTrouble
import com.dewijones92.totum.data.targets.TroubleKind
import com.dewijones92.totum.data.targets.VolumeMode
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SkipCategory
import com.dewijones92.totum.playback.SoundSettings
import com.dewijones92.totum.playback.cast.CastItem
import com.dewijones92.totum.playback.cast.SendingRecorder

internal data class PlayRequest(
    val url: String,
    val destination: String,
    val sound: SoundSettings,
    val startAtMs: Long,
    val picture: Boolean,
    val title: String,
    val cast: CastItem? = null,
    val itemId: String? = null,
    val still: Boolean = false,
)

internal class TargetStream(val url: String, val cast: CastItem? = null, val noCaptions: NoCaptions? = null)

/** The device can be given no address for this item, so the queue passes over it. */
internal class CannotBeSent(why: String) : IllegalStateException(why)

internal interface TargetPlayer {
    fun play(request: PlayRequest)
    fun pause(paused: Boolean)
    fun seek(positionMs: Long)
    fun volume(percent: Int)

    fun volumeRefusal(): String? = null
    val volumePercent: Int?
    val fadeBasePercent: Int? get() = volumePercent
    fun stop()
    val positionMs: Long?
    val durationMs: Long?
    var onEnded: (failed: Boolean) -> Unit
    var onLost: (reason: String) -> Unit
        get() = {}
        set(value) {}
    var onSeekRefused: (positionMs: Long, why: String) -> Unit
        get() = { _, _ -> }
        set(value) {}
    var onPlaysNow: (playing: Boolean) -> Unit
        get() = {}
        set(value) {}
    val playsNow: Boolean? get() = null
    val failure: String? get() = null
    val sourceUnreachable: Boolean get() = false
    val audioOutputFailed: Boolean get() = false
    val addressRanOut: Boolean get() = false
    val outOfTouch: Boolean get() = false
    val soundCutShort: Boolean get() = false
    val notice: String? get() = null
    val live: Boolean get() = false
    val power: TargetPower get() = TargetPower.ON
    val plays: TargetPlays get() = TargetPlays.ANYTHING
    val captionsOffered: List<String> get() = emptyList()
    val captionsShown: String? get() = null

    /** For what plays now. */
    fun showCaptions(language: String?) = Unit

    /** For the next [play]: what plays until then is left as it is. */
    fun captionsForTheNextStart(language: String?) = Unit

    /** Other captions were asked for than the item was sent with, and the device gets them only with a new start. */
    val captionsWaitForANewStart: Boolean get() = false

    fun stepPictureDown(fromMs: Long? = null): String? = null

    fun linkReport(): String? = null

    fun refuses(item: PlayableItem): String? = plays.refusal(item)
}

/** A [TargetPlayer] that knows more about what it sends than the deck does. */
internal interface TellsWhatItSends {
    /** Called once, before anything plays. */
    fun tellsWhatItSendsTo(recorder: SendingRecorder)
}

internal sealed interface LinkPresence {
    data object Present : LinkPresence
    data object Gone : LinkPresence
    data class Unknown(val why: String) : LinkPresence
}

internal interface TargetLink {
    suspend fun connect(): String?
    suspend fun release()
    val unreachable: TargetTrouble? get() = null
    val sinkWaitMs: Long get() = 0
    val checkedWhileHeld: Boolean get() = false
    val switchedOnByHand: Boolean get() = false
    val power: TargetPower? get() = null
    val startsApp: Boolean get() = false
    val canSwitchOff: Boolean get() = false
    val powerNote: String? get() = null

    suspend fun switchOff(): String? = "Totum has no way to switch it off"

    suspend fun look() = Unit

    suspend fun presence(): LinkPresence = LinkPresence.Present
}

internal fun interface TargetSounds {
    suspend fun urlFor(item: PlayableItem, picture: Boolean): String?

    suspend fun streamFor(item: PlayableItem, picture: Boolean): TargetStream? =
        urlFor(item, picture)?.let { TargetStream(it) }

    fun whyNone(item: PlayableItem): String = "no stream was found for it"

    fun refusedUntil(item: PlayableItem): Long? = null

    fun resumeFor(item: PlayableItem): Long? = null

    /** The next look-up asks for a new address, and does not give what is held. */
    fun forgetAddressOf(item: PlayableItem) = Unit

    suspend fun segmentsFor(item: PlayableItem, categories: Set<SkipCategory>): SegmentLookup =
        SegmentLookup.Answered(emptyList())
}

internal fun interface ProgressReporter {
    suspend fun report(entry: TargetEntry, positionMs: Long, durationMs: Long?, finished: Boolean)

    companion object {
        val NONE = ProgressReporter { _, _, _, _ -> }
    }
}

internal interface VolumeFade {
    val basePercent: Int

    suspend fun set(percent: Int): Boolean
}

internal interface TargetVolume {
    val percent: Int?
    val mode: VolumeMode?

    suspend fun set(percent: Int)

    suspend fun refresh()

    suspend fun beginFade(): VolumeFade? {
        refresh()
        val base = percent ?: return null
        return SetFade(this, base)
    }
}

private class SetFade(private val volume: TargetVolume, override val basePercent: Int) : VolumeFade {
    override suspend fun set(percent: Int): Boolean {
        volume.set(percent)
        return true
    }
}

internal interface TargetKeeper {
    val state: KeepAwake?

    val reconnectsDone: Int get() = 0

    val reconnectsFailed: Int get() = 0

    suspend fun beat(busy: Boolean): Boolean
}

internal class TargetKit(
    val player: TargetPlayer,
    val link: TargetLink,
    val volume: TargetVolume? = null,
    val keeper: TargetKeeper? = null,
)

/** [keptAs] is what its queue is held and saved under: the target itself, unless its queues end before it does. */
internal class FoundTarget(val target: Target, val keptAs: String = target.id, val kit: () -> TargetKit)

internal fun interface TargetSource {
    suspend fun find(fresh: Boolean): List<FoundTarget>
}

internal class Problem(val trouble: TargetTrouble, val text: String)

internal object TroubleWords {
    fun problem(label: String, trouble: TargetTrouble, title: String? = null, kind: TargetKind? = null): Problem =
        Problem(trouble, text(label, trouble, title, kind))

    fun text(
        label: String,
        trouble: TargetTrouble,
        title: String?,
        kind: TargetKind? = null,
    ): String = when (trouble.kind) {
        TroubleKind.NOT_CONNECTED -> notConnected(label, kind)
        TroubleKind.SWITCH_ON -> "🔌 Switch $label on, then try again"
        TroubleKind.SWITCHED_OFF -> when (kind) {
            TargetKind.BROWSER -> "🖥️ $label was closed"
            TargetKind.SPEAKER -> speakerUnreachable(label)
            else -> "📺 $label was switched off"
        }
        TroubleKind.WONT_WAKE -> wontWake(label, trouble)
        TroubleKind.COULD_NOT_PLAY -> "❌ Couldn't play ${title ?: "that"}: ${trouble.reason ?: "no reason given"}"
        TroubleKind.YOUTUBE_BACKOFF ->
            "⏳ YouTube is refusing the Pi for now; try again around ${clockOf(trouble.untilMs)}"
        TroubleKind.STALLED -> "⚠️ ${title ?: "It"} has stopped moving on $label"
    }

    fun lostWhilePlaying(kind: TargetKind): TroubleKind =
        if (kind == TargetKind.SPEAKER) TroubleKind.NOT_CONNECTED else TroubleKind.SWITCHED_OFF

    private fun notConnected(label: String, kind: TargetKind?): String =
        if (kind == TargetKind.SPEAKER) {
            speakerUnreachable(label)
        } else {
            "📶 Couldn't reach $label: it isn't connected (off or out of range)"
        }

    private fun speakerUnreachable(label: String): String = "📶 Couldn't reach $label: it's off or out of range"

    private fun wontWake(label: String, trouble: TargetTrouble): String =
        trouble.reason ?: "❌ $label didn't wake: check 'Turn on via Wi-Fi' in its settings"

    private fun clockOf(ms: Long?): String =
        ms?.let { java.text.SimpleDateFormat("HH:mm", java.util.Locale.UK).format(java.util.Date(it)) } ?: "later"
}
