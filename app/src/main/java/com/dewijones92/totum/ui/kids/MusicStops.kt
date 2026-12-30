@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import com.dewijones92.totum.R
import com.dewijones92.totum.kids.Act
import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.kids.Instrument
import com.dewijones92.totum.kids.MusicMeadow
import com.dewijones92.totum.kids.Words
import com.dewijones92.totum.kids.mango.Happening
import com.dewijones92.totum.theme.KidsCounter
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsRainbow
import com.dewijones92.totum.theme.KidsShade
import com.dewijones92.totum.theme.KidsTrunk
import com.dewijones92.totum.theme.KidsTunnel
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
internal fun PianoStop(travels: Travels, look: Look) {
    var song by remember { mutableStateOf(MusicMeadow.song(travels.size, travels.voyage.ride)) }
    var own by remember { mutableStateOf(emptyList<Int>()) }
    val practice = LocalPractice.current
    val done = own.size >= MusicMeadow.OWN_NOTES
    fun press(key: Int) {
        travels.plays(Instrument.PIANO.note(key))
        if (done) return
        if (song.done) {
            own = own + key
            return
        }
        val next = song.play(key)
        if (next == song) practice.missed()
        if (next.done) practice.done(Act.PLAY)
        if (next != song) travels.tells(if (next.done) Happening.Right else Happening.InPlace)
        song = next
    }
    WholeStop(
        travels = travels,
        look = look,
        asked = "piano",
        done = done,
        ends = {
            travels.composed(own)
            travels.plays(Instrument.PIANO.song(own))
            delay(OWN_SONG_MS)
        },
        ground = { GroundAt(Place.MEADOW, look) },
    ) { board ->
        val piano = remember(board) { PianoIn(board) }
        if (song.done) {
            val slots = List(MusicMeadow.OWN_NOTES) { nth -> own.getOrNull(nth)?.let(KidsRainbow::get) }
            Beads(board, slots, own.size, look)
        } else {
            Beads(board, song.notes.map(KidsRainbow::get), song.played, look)
        }
        Spacer(Modifier.fillMaxSize().drawBehind { wood(piano.case) })
        repeat(Instrument.PIANO.notes) { nth -> key(nth) { PianoKey(piano.key(nth), nth) { press(nth) } } }
        val next = song.asked ?: FREELY[own.size.mod(FREELY.size)]
        val at = board.dot(piano.key(next).let { Offset(it.center.x, it.top + it.height * 0.66f) })
        val around = with(LocalDensity.current) {
            val key = piano.key(next)
            Ringed(board.dot(key.center), key.width.toDp(), key.height.toDp(), stands = false, "$KIDS_KEY_TAG$next")
        }
        if (!done) Helping(song.played + own.size, board, at, at, Act.PLAY, around) { press(next) }
    }
}

private class PianoIn(board: Board) {
    val case: Rect = minOf(board.wide * 0.98f, board.side * 1.7f).let { wide ->
        val high = minOf(board.high * 0.72f, wide * 0.62f)
        Rect(Offset((board.wide - wide) / 2, board.high * 0.98f - high), Size(wide, high))
    }
    private val each = case.width * 0.95f / Instrument.PIANO.notes

    fun key(nth: Int) = Rect(
        Offset(case.left + case.width * 0.025f + each * nth, case.top + case.height * 0.16f),
        Size(each, case.height * 0.78f),
    )
}

private fun DrawScope.wood(case: Rect) {
    val round = CornerRadius(case.width * 0.03f)
    drawRoundRect(KidsShade, case.topLeft + Offset(0f, case.height * 0.03f), case.size, round, alpha = 0.25f)
    drawRoundRect(Brush.verticalGradient(KidsCounter, case.top, case.bottom), case.topLeft, case.size, round)
    val rail = Size(case.width * 0.95f, case.height * 0.05f)
    drawRoundRect(KidsTrunk, case.topLeft + Offset(case.width * 0.025f, case.height * 0.09f), rail, round / 3f)
}

@Composable
private fun PianoKey(at: Rect, nth: Int, onPress: () -> Unit) {
    val size = with(LocalDensity.current) { Modifier.size(at.width.toDp(), at.height.toDp()) }
    Struck(
        spoken = stringResource(R.string.kids_a_key, nth + 1),
        tag = "$KIDS_KEY_TAG$nth",
        onStrike = onPress,
        modifier = Modifier.offset { IntOffset(at.left.roundToInt(), at.top.roundToInt()) }.then(size),
    ) { lively ->
        Spacer(Modifier.fillMaxSize().drawBehind { ivory(KidsRainbow[nth], (1f - lively.at * 4f).coerceAtLeast(0f)) })
    }
}

private fun DrawScope.ivory(colour: Color, pressed: Float) {
    val gap = size.width * 0.035f
    val whole = Size(size.width - gap * 2, size.height * (0.98f - 0.03f * pressed))
    val round = CornerRadius(size.width * 0.12f)
    drawRoundRect(KidsShade, Offset(gap, size.height * 0.02f), whole, round, alpha = 0.3f * (1f - pressed))
    drawRoundRect(KidsLight, Offset(gap, size.height * 0.03f * pressed), whole, round)
    val dot = Offset(center.x, size.height * (0.7f + 0.03f * pressed))
    drawCircle(colour, size.width * (0.3f + 0.08f * pressed), dot)
    drawCircle(KidsLight, size.width * 0.07f, dot - Offset(size.width * 0.1f, size.width * 0.1f), alpha = 0.8f)
}

@Composable
internal fun GuitarStop(travels: Travels, look: Look) {
    var playing by remember { mutableStateOf(MusicMeadow.strums(travels.size)) }
    val practice = LocalPractice.current
    val plucked = List(MusicMeadow.STRINGS) { key(it) { rememberLively() } }
    fun cross(string: Int) {
        if (playing.over) {
            plucked[string].touch()
            return travels.plays(Instrument.GUITAR.note(string))
        }
        val next = playing.cross(string)
        if (next == playing) return
        plucked[string].touch()
        val whole = next.done > playing.done
        playing = next
        if (!whole) return travels.plays(Instrument.GUITAR.note(string))
        travels.tell(listOf(Words.numbers[next.done - 1].id.value), Instrument.GUITAR.song(CHORD, everyMs = 45))
        travels.tells(Happening.InPlace)
        if (next.over) practice.done(Act.STRUM)
    }
    WholeStop(travels, look, "guitar", playing.over, ground = { GroundAt(Place.MEADOW, look) }) { board ->
        val guitar = remember(board) { GuitarIn(board) }
        Spacer(Modifier.fillMaxSize().drawBehind { with(guitar) { body() } })
        Spacer(
            Modifier.fillMaxSize().drawBehind {
                plucked.forEachIndexed { nth, lively -> with(guitar) { string(nth, lively.at) } }
            },
        )
        LISTENERS.take(playing.strums).forEachIndexed { nth, drawn ->
            val side = board.share(0.2f)
            val at = Dot((nth + 0.5f) / playing.strums, 0.99f)
            if (nth < playing.done) {
                key(nth) { Hopping(drawn, side, now = true, look, Modifier.standing(board, side) { at }) }
            }
        }
        Strings(board, guitar, Words.written(travels.clip("guitar")), ::cross)
        if (!playing.over) {
            Helping(playing.done, board, guitar.above(board), guitar.below(board), Act.STRUM, guitar.around(board)) {
                repeat(MusicMeadow.STRINGS, ::cross)
            }
        }
    }
}

@Composable
private fun BoxScope.Strings(board: Board, guitar: GuitarIn, spoken: String, onCross: (Int) -> Unit) {
    Followed(
        board = board,
        tag = KIDS_STRINGS_TAG,
        spoken = spoken,
        onTouch = { repeat(MusicMeadow.STRINGS, onCross) },
    ) { from, to ->
        val near = guitar.apart * 0.2f
        val crossed = minOf(from.y, to.y) - near..maxOf(from.y, to.y) + near
        repeat(MusicMeadow.STRINGS) { nth -> if (guitar.down(nth) in crossed) onCross(nth) }
    }
}

private class GuitarIn(board: Board) {
    private val middle = Offset(board.wide / 2, board.high * 0.4f)
    private val round = minOf(board.high * 0.4f, board.wide * 0.3f)
    val apart = round * 0.36f

    fun down(nth: Int): Float = middle.y + (nth - (MusicMeadow.STRINGS - 1) / 2f) * apart

    fun above(board: Board): Dot = board.dot(Offset(middle.x, down(0) - apart * 0.7f))

    fun below(board: Board): Dot = board.dot(Offset(middle.x, down(MusicMeadow.STRINGS - 1) + apart * 0.7f))

    @Composable
    fun around(board: Board): Ringed = with(LocalDensity.current) {
        Ringed(board.dot(middle), (round * 0.9f).toDp(), (apart * MusicMeadow.STRINGS).toDp(), stands = false)
    }

    fun DrawScope.body() {
        val left = middle - Offset(round * 0.55f, 0f)
        val right = middle + Offset(round * 0.75f, 0f)
        val neck = Offset(middle.x, middle.y - round * 0.62f)
        drawRect(KidsTrunk, neck, Size(size.width, round * 1.24f))
        listOf(1.08f to KidsTrunk, 1f to KidsCounter[1], 0.9f to KidsCounter[0]).forEach { (share, colour) ->
            drawCircle(colour, round * share, left)
            drawCircle(colour, round * 0.82f * share, right)
        }
        drawCircle(KidsTrunk, round * 0.46f, middle + Offset(round * 0.2f, 0f))
        drawCircle(KidsTunnel, round * 0.4f, middle + Offset(round * 0.2f, 0f))
        val bridge = Size(round * 0.16f, round * 1.3f)
        val foot = middle - Offset(round * 0.98f, bridge.height / 2)
        drawRoundRect(KidsTrunk, foot, bridge, CornerRadius(round * 0.05f))
    }

    fun DrawScope.string(nth: Int, at: Float) {
        val y = down(nth)
        val from = Offset(middle.x - round * 0.92f, y)
        val to = Offset(size.width, y)
        val swings = sin(at * 60f) * (1f - at) * apart * 0.5f
        val line = Path().apply {
            moveTo(from.x, from.y)
            quadraticTo((from.x + to.x) / 2, y + swings, to.x, to.y)
        }
        drawPath(line, KidsShade, alpha = 0.3f, style = Stroke(apart * 0.16f))
        drawPath(line, KidsLight, style = Stroke(apart * (0.13f - 0.02f * nth)))
    }
}

private val FREELY = listOf(0, 2, 4, 3, 1)
private val CHORD = listOf(0, 1, 2, 3, 4)
private val LISTENERS = listOf("🐰", "🐸", "🐑", "🐱", "🐶")
internal const val KIDS_KEY_TAG = "kids-key-"
internal const val KIDS_STRINGS_TAG = "kids-strings"
private const val OWN_SONG_MS = 2_400L
