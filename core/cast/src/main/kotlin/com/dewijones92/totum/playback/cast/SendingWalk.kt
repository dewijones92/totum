package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.sending.Part
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.SoundOffer
import com.dewijones92.totum.domain.sending.Why
import com.dewijones92.totum.playback.cast.control.CannotPlay
import com.dewijones92.totum.playback.cast.control.CastLoad
import com.dewijones92.totum.playback.cast.control.FileFacts
import com.dewijones92.totum.playback.cast.control.FileKind
import com.dewijones92.totum.playback.cast.control.NextWay
import com.dewijones92.totum.playback.cast.control.NoOriginal
import com.dewijones92.totum.playback.cast.control.Rung
import com.dewijones92.totum.playback.cast.control.SendingCase
import com.dewijones92.totum.playback.cast.control.SendingLadder
import com.dewijones92.totum.playback.cast.control.SoundSent
import com.dewijones92.totum.playback.cast.control.SubtitlesBeside
import com.dewijones92.totum.playback.cast.control.Takes
import com.dewijones92.totum.playback.cast.control.TakesFiles
import com.dewijones92.totum.playback.cast.control.WhyItFailed
import java.util.concurrent.CopyOnWriteArrayList

public class WantedThere(
    public val item: CastItem,
    public val receiver: String,
    public val format: CastFormat,
    public val takes: TakesFiles,
    public val showsAPicture: (url: String) -> Boolean = { !item.listening },
    public val goesOn: () -> Boolean = { true },
    /** Another one still plays there, and keeps all it has until this one is loaded. */
    public val early: Boolean = false,
)

internal interface Ways {
    fun look(wanted: WantedThere, item: CastItem, anyway: Boolean): Look
    fun give(look: Look.Whole, wanted: WantedThere): Original.Given
    fun pieces(item: CastItem, format: CastFormat, why: Reason?): String?
    fun converts(item: CastItem): Boolean

    /** [lower] than the last time. Null where that is not possible. */
    fun converted(item: CastItem, format: CastFormat, because: Reason, lower: Boolean): String?
    fun anotherVersion(mediaId: String): Boolean
    fun trouble(item: CastItem, url: String): WhyItFailed?

    /** What the device had before may go, and from now on it should ask for this. */
    fun goes(item: CastItem, receiver: String, url: String?)

    fun firstPieces(url: String)

    /** It is not sent after all. Only what is at [urls] goes: the same item can be open once more for another. */
    fun letGo(item: CastItem, urls: List<String>)
    fun <T> movingOn(mediaId: String, why: Why, open: () -> T): T
    fun tell(mediaId: String, facts: Sending.() -> Sending)
}

public class SendingWalk internal constructor(
    private val wanted: WantedThere,
    private val ways: Ways,
    private val memory: SendingMemory,
) {
    private class Opened(
        val url: String,
        val type: String,
        val picture: Boolean,
        val file: FileFacts? = null,
        val inPart: Boolean = false,
        val subtitles: SubtitlesBeside? = null,
    )

    private val item = wanted.item
    private val receiver = wanted.receiver
    private val saysItTakes = wanted.takes.saysItTakes
    private val choice = memory.choiceFor(receiver)
    private val takesFiles = wanted.takes.takesNone != NoOriginal.THIS_WAY_CANNOT_CARRY_IT
    private val look = ways.look(wanted, item, anyway = false)
    private val kind: FileKind? = look.kind
    private val hears = kind?.sound?.let(wanted.takes::hears) ?: Takes.NOT_SAID
    private val pictureWanted = !item.listening && (kind?.picture ?: (item.picture != Picture.NO))
    private val canBeChosen = SendingLadder.canBeChosen(kind?.sound)
    private val isHeard = SendingLadder.isHeard(kind?.sound, hears, choice)
    private val refusedBefore = kind?.let { memory.refusedBy(receiver, saysItTakes, it) }.orEmpty()
    private val case = theCase()
    private val left = ArrayDeque(SendingLadder.rungsFor(case))

    @Volatile private var at: Rung? = null

    private val original by lazy { look as? Look.Whole ?: ways.look(wanted, item, anyway = true) }
    private var soundWentAlone = false
    private var refusedOnce = false
    private var wentLower = false
    private var isLoaded = false
    private val given = CopyOnWriteArrayList<String>()
    private val first: Opened?

    init {
        Diag.log(
            "cast",
            "dewidebug ${item.mediaId}: the ways to $receiver are ${left.joinToString()} " +
                "[${kind ?: "kind not looked at"}" +
                " original=${(look as? Look.Whole)?.unless ?: (look as? Look.None)?.why ?: "yes"} hears=$hears " +
                "choice=${choice ?: "none"} format=${wanted.format}]",
        )
        first = open()
    }

    public val mediaId: String get() = item.mediaId
    public val url: String? get() = first?.url
    public val picture: Boolean get() = first?.picture == true

    /** The device gets it now. */
    public fun load(title: String, startAtMs: Long): CastLoad? {
        memory.notPlayed(receiver)
        isLoaded = true
        ways.goes(item, receiver, url)
        return first?.asLoad(title, startAtMs)
    }

    /** Takes a while. After it, what the device asks for first is there at once. */
    public fun makeFirstPieces() {
        first?.takeIf { it.file == null }?.let { ways.firstPieces(it.url) }
    }

    public fun letGo(): Unit = ways.letGo(item, given)

    private fun theCase() = SendingCase(
        noOriginal = (look as? Look.None)?.why ?: (look as? Look.Whole)?.unless,
        sound = kind?.sound,
        hears = hears,
        choice = choice,
        pictureWanted = pictureWanted,
        picturePieces = look.cutUp,
        hasOtherVersions = item.ladder.size > 1,
        soundLiesApart = item.separateAudioUrl != null && takesFiles,
        soundGoesAlone = !AddressSays.isAList(item.uri) ||
            (wanted.format != CastFormat.DASH && LocalManifests.servesManifest(item.uri)),
        playsWhatItCan = wanted.takes.playsWhatItCan,
        converts = (kind?.picture ?: (item.picture == Picture.YES)) && ways.converts(item) &&
            wanted.takes.takesNone != NoOriginal.NO_SCREEN,
        still = item.isStill,
        subtitlesOnlyInPieces = item.subtitlesOn != null && wanted.takes.readsSubtitlesBeside == Takes.NO,
        seldomShown = kind?.bits != null && !wanted.takes.listsTheBitsOf(kind),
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
        playWhatYouCan = inPart,
        subtitles = subtitles,
    )

    private fun played(without: List<CannotPlay>) {
        val rung = at ?: return
        val lacks = CannotPlay.onTheWire(without).ifEmpty { "nothing" }
        Diag.log("cast", "dewidebug ${item.mediaId}: $rung plays on $receiver [it lacks $lacks]")
        kind?.let { memory.worked(receiver, it, rung) }
        if (rung == Rung.WHAT_PLAYS) without.filterNot { it.why in PLAYS_ALL_THE_SAME }.forEach(::tellItLacks)
    }

    private fun tellItLacks(gone: CannotPlay) {
        val leftOut = Part.LeftOut(Why(Reason.CANNOT_PLAY_THIS_FORMAT))
        when (gone.part) {
            CannotPlay.Part.PICTURE -> ways.tell(item.mediaId) { copy(picture = leftOut) }
            CannotPlay.Part.SOUND -> ways.tell(item.mediaId) { copy(sound = leftOut) }
            CannotPlay.Part.FILE -> Unit
        }
    }

    private fun after(refused: Opened, title: String, atMs: Long): NextWay {
        val trouble = ways.trouble(item, refused.url)
        if (trouble != null) {
            Diag.warn("cast", "dewidebug ${item.mediaId}: ${trouble.why}, so $receiver refused nothing; no other way")
            return NextWay.Over(trouble)
        }
        at?.let { rung -> kind?.let { memory.refused(receiver, saysItTakes, it, rung) } }
        refusedOnce = true
        if (at == Rung.CONVERTED && !wentLower) {
            wentLower = true
            left.addFirst(Rung.CONVERTED)
        }
        val next = if (left.isEmpty()) null else ways.movingOn(item.mediaId, Why(Reason.REFUSED), ::open)
        Diag.warn(
            "cast",
            "dewidebug ${item.mediaId}: refused by $receiver; ${if (next == null) "no way is left" else "now $at"}, " +
                "then ${left.joinToString().ifEmpty { "nothing" }}",
        )
        return if (next == null || !wanted.goesOn()) {
            NextWay.Over(WhyItFailed("no way of sending it was played", reason = Reason.EVERY_WAY_WAS_REFUSED))
        } else {
            ways.goes(item, receiver, next.url)
            NextWay.Go(next.asLoad(title, atMs))
        }
    }

    private fun open(): Opened? {
        while (true) {
            val rung = left.removeFirstOrNull() ?: return null
            if (rung == Rung.CONVERTED && isTooEarly()) return null
            val opened = openOn(rung)
            val isTheWayAsItComes = opened == null && at == null && rung == Rung.PIECES
            if (isTheWayAsItComes) return null
            if (opened != null && !showsTooLittle(rung, opened)) {
                at = if (rung == Rung.CONVERTED && soundWentAlone) Rung.SOUND_ONLY else rung
                tellAbout(rung, opened)
                return opened
            }
        }
    }

    /** Two converters at once would make each other too slow. */
    private fun isTooEarly(): Boolean {
        if (!wanted.early || isLoaded) return false
        Diag.log("cast", "dewidebug ${item.mediaId}: its picture must be converted, so it is not made ready ahead")
        return true
    }

    private fun showsTooLittle(rung: Rung, opened: Opened): Boolean {
        val isMade = rung == Rung.PIECES || rung == Rung.OTHER_VERSION || rung == Rung.CONVERTED
        if (!isMade || opened.picture) return false
        val originalIsLeft = kind?.picture == true && Rung.ORIGINAL in left && Rung.ORIGINAL !in refusedBefore &&
            choice != SoundSent.CONVERTED
        val piecesAreLeft = rung == Rung.CONVERTED && Rung.PIECES in left && Rung.PIECES !in refusedBefore
        val filmIsLeft = originalIsLeft || piecesAreLeft || Rung.CONVERTED in left
        if (filmIsLeft) {
            Diag.log("cast", "dewidebug ${item.mediaId}: as $rung it has no picture, so ${left.first()} goes first")
        }
        soundWentAlone = !filmIsLeft
        return filmIsLeft
    }

    private fun openOn(rung: Rung): Opened? = when (rung) {
        Rung.ORIGINAL -> whole(original)
        Rung.WHAT_PLAYS -> whole(original, inPart = true)
        Rung.PIECES -> pieces(item)
        Rung.OTHER_VERSION -> if (ways.anotherVersion(item.mediaId)) {
            left.addFirst(Rung.OTHER_VERSION)
            pieces(item)
        } else {
            null
        }
        Rung.CONVERTED -> converted()
        Rung.SOUND_FILE -> whole(ways.look(wanted, item.soundOnly(), anyway = true))
        Rung.SOUND_ONLY -> when {
            soundWentAlone -> null
            look.cutUp == Takes.NO -> pieces(item)
            else -> pieces(item.soundOnly().copy(skipsSilence = false))
        }
    }

    private fun whole(look: Look, inPart: Boolean = false): Opened? {
        val file = (look as? Look.Whole)?.let { ways.give(it, wanted) } ?: return null
        given += file.url
        return Opened(file.url, file.type, file.file.kind.picture, file.file, inPart, file.subtitles)
    }

    private fun pieces(item: CastItem): Opened? {
        val url = ways.pieces(item, wanted.format, whyConverted()) ?: return null
        given += url
        val shows = !item.listening && kind?.picture != false && wanted.showsAPicture(url)
        return Opened(url, CastFormat.mimeOf(url, wanted.format), shows)
    }

    private fun converted(): Opened? {
        val because = when {
            refusedOnce -> Reason.REFUSED
            SendingLadder.isConvertedFirst(case) -> Reason.OFTEN_STAYS_BLACK
            else -> Reason.CANNOT_PLAY_THIS_FORMAT
        }
        val url = ways.converted(item, wanted.format, because, lower = wentLower) ?: return null
        given += url
        return Opened(url, CastFormat.mimeOf(url, wanted.format), picture = wanted.showsAPicture(url))
    }

    private fun whyConverted(): Reason? = when {
        canBeChosen && choice == SoundSent.CONVERTED -> Reason.CHOSEN_BY_YOU
        hears == Takes.NO -> Reason.CANNOT_PLAY_THIS_FORMAT
        canBeChosen && !isHeard -> Reason.OFTEN_STAYS_SILENT
        else -> null
    }

    private fun tellAbout(rung: Rung, opened: Opened) {
        val soundAlone = rung == Rung.SOUND_FILE || rung == Rung.SOUND_ONLY
        if (soundAlone && look.cutUp != Takes.NO) {
            ways.tell(item.mediaId) { copy(picture = Part.LeftOut(Why(Reason.REFUSED))) }
        }
        val isOneOfTheTwo = !opened.inPart && rung != Rung.CONVERTED
        if (look !is Look.Whole || !canBeChosen || !isOneOfTheTwo) return
        val offer = if (opened.file != null) SoundOffer.CONVERT_IT else SoundOffer.SEND_THE_ORIGINAL
        val wouldBeSilent = offer == SoundOffer.SEND_THE_ORIGINAL && hears == Takes.NO
        if (!wouldBeSilent) ways.tell(item.mediaId) { copy(soundOffer = offer) }
    }

    private companion object {
        /** The TV plays these on, or tries to. */
        val PLAYS_ALL_THE_SAME = setOf(CannotPlay.Why.TOO_SLOW, CannotPlay.Why.TOO_MUCH)
    }
}
