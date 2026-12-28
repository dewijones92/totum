package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.SoundOffer
import com.dewijones92.totum.domain.sending.Why
import com.dewijones92.totum.playback.cast.control.CastLoad
import com.dewijones92.totum.playback.cast.control.FileFacts
import com.dewijones92.totum.playback.cast.control.FileKind
import com.dewijones92.totum.playback.cast.control.NextWay
import com.dewijones92.totum.playback.cast.control.NoOriginal
import com.dewijones92.totum.playback.cast.control.Rung
import com.dewijones92.totum.playback.cast.control.SendingCase
import com.dewijones92.totum.playback.cast.control.SendingLadder
import com.dewijones92.totum.playback.cast.control.SoundChoice
import com.dewijones92.totum.playback.cast.control.Takes
import com.dewijones92.totum.playback.cast.control.TakesFiles
import com.dewijones92.totum.playback.cast.control.WhyItFailed

public class WantedThere(
    public val item: CastItem,
    public val receiver: String,
    public val format: CastFormat,
    public val takes: TakesFiles,
    public val showsAPicture: (url: String) -> Boolean = { !item.listening },
    public val goesOn: () -> Boolean = { true },
)

internal interface Ways {
    fun look(wanted: WantedThere, item: CastItem, anyway: Boolean): Look
    fun give(look: Look.Whole, wanted: WantedThere): Original.Given
    fun pieces(item: CastItem, format: CastFormat, why: Reason?): String?
    fun anotherVersion(mediaId: String): Boolean
    fun trouble(item: CastItem, url: String): WhyItFailed?
    fun <T> movingOn(mediaId: String, why: Why, open: () -> T): T
    fun pictureLeftOut(mediaId: String, why: Why)
    fun offer(mediaId: String, offer: SoundOffer)
}

public class SendingWalk internal constructor(
    private val wanted: WantedThere,
    private val ways: Ways,
    private val memory: SendingMemory,
) {
    private class Opened(val url: String, val type: String, val picture: Boolean, val file: FileFacts? = null)

    private val item = wanted.item
    private val receiver = wanted.receiver
    private val saysItTakes = wanted.takes.saysItTakes
    private val choice = memory.choiceFor(receiver)
    private val look = if (wanted.format == CastFormat.DASH) {
        Look.None(NoOriginal.THIS_WAY_CANNOT_CARRY_IT)
    } else {
        ways.look(wanted, item, anyway = false)
    }
    private val kind: FileKind? = look.kind
    private val hears = kind?.sound?.let(wanted.takes::hears) ?: Takes.NOT_SAID
    private val pictureWanted = !item.listening && (kind?.picture ?: (item.picture != Picture.NO))
    private val isHeard = SendingLadder.isHeard(kind?.sound, hears, choice)
    private val refusedBefore = kind?.let { memory.refusedBy(receiver, saysItTakes, it) }.orEmpty()
    private val left = ArrayDeque(SendingLadder.rungsFor(theCase()))

    @Volatile private var at: Rung? = null

    private var soundWentAlone = false
    private val first: Opened?

    init {
        memory.notPlayed(receiver)
        Diag.log(
            "cast",
            "dewidebug ${item.mediaId}: the ways to $receiver are ${left.joinToString()} " +
                "[${kind ?: "kind not looked at"}" +
                " original=${(look as? Look.Whole)?.unless ?: (look as? Look.None)?.why ?: "yes"} hears=$hears " +
                "choice=${choice ?: "none"} format=${wanted.format}]",
        )
        first = open()
    }

    public val url: String? get() = first?.url
    public val picture: Boolean get() = first?.picture == true

    public fun load(title: String, startAtMs: Long): CastLoad? = first?.asLoad(title, startAtMs)

    private fun theCase() = SendingCase(
        noOriginal = (look as? Look.None)?.why ?: (look as? Look.Whole)?.unless,
        sound = kind?.sound,
        hears = hears,
        choice = choice,
        pictureWanted = pictureWanted,
        picturePieces = look.cutUp,
        hasOtherVersions = item.ladder.size > 1,
        soundLiesApart = item.separateAudioUrl != null && wanted.format != CastFormat.DASH,
        soundGoesAlone = !CastStreamServer.isAList(item.uri) ||
            (wanted.format != CastFormat.DASH && LocalManifests.servesManifest(item.uri)),
        refusedBefore = refusedBefore,
    )

    private fun Opened.asLoad(title: String, startAtMs: Long): CastLoad = CastLoad(
        url,
        type,
        title,
        startAtMs,
        picture,
        file,
        ifRefused = { atMs -> after(this, title, atMs) },
        ifItPlays = ::played,
        sourceTrouble = { ways.trouble(item, url) },
    )

    private fun played() {
        val rung = at ?: return
        Diag.log("cast", "dewidebug ${item.mediaId}: $rung plays on $receiver")
        kind?.let { memory.worked(receiver, it, rung) }
    }

    private fun after(refused: Opened, title: String, atMs: Long): NextWay {
        val trouble = ways.trouble(item, refused.url)
        if (trouble != null) {
            Diag.warn("cast", "dewidebug ${item.mediaId}: ${trouble.why}, so $receiver refused nothing; no other way")
            return NextWay.Over(trouble)
        }
        at?.let { rung -> kind?.let { memory.refused(receiver, saysItTakes, it, rung) } }
        val next = if (left.isEmpty()) null else ways.movingOn(item.mediaId, Why(Reason.REFUSED), ::open)
        Diag.warn(
            "cast",
            "dewidebug ${item.mediaId}: refused by $receiver; ${if (next == null) "no way is left" else "now $at"}, " +
                "then ${left.joinToString().ifEmpty { "nothing" }}",
        )
        return if (next == null || !wanted.goesOn()) {
            NextWay.Over(WhyItFailed("no way of sending it was played", reason = Reason.EVERY_WAY_WAS_REFUSED))
        } else {
            NextWay.Go(next.asLoad(title, atMs))
        }
    }

    private fun open(): Opened? {
        while (true) {
            val rung = left.removeFirstOrNull() ?: return null
            val opened = openOn(rung)
            val isTheWayAsItComes = opened == null && at == null && rung == Rung.PIECES
            if (isTheWayAsItComes) return null
            if (opened != null && !showsTooLittle(rung, opened)) {
                at = rung
                tellAbout(rung, opened)
                return opened
            }
        }
    }

    private fun showsTooLittle(rung: Rung, opened: Opened): Boolean {
        val isCut = rung == Rung.PIECES || rung == Rung.OTHER_VERSION
        if (!isCut || opened.picture) return false
        val filmIsLeft = kind?.picture == true && Rung.ORIGINAL in left && Rung.ORIGINAL !in refusedBefore &&
            choice != SoundChoice.CONVERTED
        if (filmIsLeft) {
            Diag.log("cast", "dewidebug ${item.mediaId}: in pieces it has no picture, so the original goes first")
        }
        soundWentAlone = !filmIsLeft
        return filmIsLeft
    }

    private fun openOn(rung: Rung): Opened? = when (rung) {
        Rung.ORIGINAL -> whole(look as? Look.Whole ?: ways.look(wanted, item, anyway = true))
        Rung.PIECES -> pieces(item)
        Rung.OTHER_VERSION -> if (ways.anotherVersion(item.mediaId)) {
            left.addFirst(Rung.OTHER_VERSION)
            pieces(item)
        } else {
            null
        }
        Rung.SOUND_FILE -> whole(ways.look(wanted, item.soundOnly(), anyway = true))
        Rung.SOUND_ONLY -> when {
            soundWentAlone -> null
            look.cutUp == Takes.NO -> pieces(item)
            else -> pieces(item.soundOnly().copy(skipsSilence = false))
        }
    }

    private fun whole(look: Look): Opened? {
        val given = (look as? Look.Whole)?.let { ways.give(it, wanted) } ?: return null
        return Opened(given.url, given.type, given.file.kind.picture, given.file)
    }

    private fun pieces(item: CastItem): Opened? {
        val url = ways.pieces(item, wanted.format, whyConverted()) ?: return null
        val shows = !item.listening && kind?.picture != false && wanted.showsAPicture(url)
        return Opened(url, CastFormat.mimeOf(url, wanted.format), shows)
    }

    private fun whyConverted(): Reason? = when {
        !SendingLadder.canBeChosen(kind?.sound) -> null
        choice == SoundChoice.CONVERTED -> Reason.CHOSEN_BY_YOU
        !isHeard -> Reason.OFTEN_STAYS_SILENT
        else -> null
    }

    private fun tellAbout(rung: Rung, opened: Opened) {
        val soundAlone = rung == Rung.SOUND_FILE || rung == Rung.SOUND_ONLY
        if (soundAlone && look.cutUp != Takes.NO) ways.pictureLeftOut(item.mediaId, Why(Reason.REFUSED))
        if (look !is Look.Whole || !SendingLadder.canBeChosen(kind?.sound)) return
        val isOriginal = opened.file != null
        ways.offer(item.mediaId, if (isOriginal) SoundOffer.CONVERT_IT else SoundOffer.SEND_THE_ORIGINAL)
    }
}
