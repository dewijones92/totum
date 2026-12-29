@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import com.dewijones92.totum.R
import com.dewijones92.totum.kids.Act
import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.kids.Game
import com.dewijones92.totum.kids.Instrument
import com.dewijones92.totum.kids.MusicMeadow
import com.dewijones92.totum.kids.Noise
import com.dewijones92.totum.kids.Step
import com.dewijones92.totum.kids.Words
import com.dewijones92.totum.kids.mango.Happening
import com.dewijones92.totum.theme.KidsBridge
import com.dewijones92.totum.theme.KidsGold
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsPaints
import com.dewijones92.totum.theme.KidsShade
import com.dewijones92.totum.theme.KidsSun
import com.dewijones92.totum.theme.KidsTrunk
import kotlinx.coroutines.delay
import kotlin.math.sin
import kotlin.random.Random

@Composable
internal fun EchoStop(travels: Travels, look: Look) {
    val step = remember { travels.step(Game.PAIRS) }
    var echo by remember { mutableStateOf(MusicMeadow.echo(step, Random)) }
    var played by remember { mutableStateOf<Int?>(null) }
    var mine by remember { mutableStateOf(false) }
    var again by remember { mutableIntStateOf(0) }
    val practice = LocalPractice.current
    val frog = rememberLively()
    LaunchedEffect(echo.nth, echo.slips, again, practice.asked, travels.language) {
        mine = false
        played = null
        echo = echo.again()
        travels.settles(if (echo.nth == 0 && echo.slips == 0) AFTER_THE_WORD_MS else AFTER_A_BEAT_MS)
        echo.pattern.forEach { pad ->
            played = pad
            frog.touch()
            travels.plays(Instrument.DRUM.note(pad))
            delay(BEAT_MS)
            played = null
            delay(BEAT_MS / 3)
        }
        mine = !echo.done
    }
    fun beat(pad: Int) {
        if (echo.done) return
        val next = echo.beat(pad)
        travels.plays(Instrument.DRUM.note(pad))
        if (!mine) return
        if (next.slips > echo.slips) practice.missed()
        if (next.nth > echo.nth) travels.tells(Happening.InPlace)
        if (next.done) practice.done(Act.ECHO)
        echo = next
    }
    WholeStop(
        travels = travels,
        look = look,
        asked = "drum",
        done = echo.done,
        asks = { again++ },
        ground = { GroundAt(Place.MEADOW, look) },
    ) { board ->
        val seen = step < Step.THIRD
        Beads(board, echo.pattern.map { pad -> DRUMS[pad].takeIf { seen } }, echo.played, look)
        val side = board.share(0.3f)
        Box(Modifier.standing(board, side) { Dot(0.5f, 0.56f) }) {
            Drawn("🐸", side, Modifier.posed { poseOf(Manner.HOP, frog.at, look.clock.floatValue, seed = 0) })
        }
        repeat(Instrument.DRUM.notes) { pad ->
            key(pad) { Drum(board, pad, lit = played == pad) { beat(pad) } }
        }
        val next = echo.asked
        if (next != null) {
            val at = board.middleOf(drumAt(next), drumShare(next) * 0.9f)
            val drum = Ringed(drumAt(next), board.share(drumShare(next)), thing = "$KIDS_DRUM_TAG$next")
            Helping(echo, board, at, at, Act.ECHO, drum, ready = mine) { beat(next) }
        }
    }
}

private fun drumAt(pad: Int) = Dot(if (pad == 0) 0.27f else 0.75f, 0.98f)

private fun drumShare(pad: Int) = if (pad == 0) 0.44f else 0.34f

@Composable
private fun Drum(board: Board, pad: Int, lit: Boolean, onBeat: () -> Unit) {
    val side = board.share(drumShare(pad))
    Struck(
        spoken = stringResource(if (pad == 0) R.string.kids_big_drum else R.string.kids_small_drum),
        tag = "$KIDS_DRUM_TAG$pad",
        onStrike = onBeat,
        modifier = Modifier.standing(board, side) { drumAt(pad) },
    ) { lively ->
        val glow = Modifier.drawBehind { if (lit) drawCircle(KidsSun, size.width * 0.58f, alpha = 0.8f) }
        Spacer(
            glow.fillMaxSize().posed { poseOf(Manner.POP, lively.at, 0f, seed = 0) }.drawBehind { drum(DRUMS[pad]) },
        )
    }
}

private fun DrawScope.drum(colour: Color) {
    val skin = Size(size.width * 0.94f, size.height * 0.34f)
    val top = Offset(size.width * 0.03f, size.height * 0.1f)
    val body = Path().apply {
        moveTo(top.x, top.y + skin.height / 2)
        lineTo(top.x, size.height * 0.8f)
        quadraticTo(center.x, size.height * 1.12f, top.x + skin.width, size.height * 0.8f)
        lineTo(top.x + skin.width, top.y + skin.height / 2)
        close()
    }
    drawOval(KidsShade, Offset(0f, size.height * 0.84f), Size(size.width, size.height * 0.16f), alpha = 0.2f)
    drawPath(body, colour)
    val rope = Path().apply {
        moveTo(top.x, size.height * 0.4f)
        listOf(0.24f, 0.41f, 0.59f, 0.76f, 0.97f).forEachIndexed { nth, x ->
            lineTo(size.width * x, size.height * if (nth % 2 == 0) 0.88f else 0.46f)
        }
    }
    drawPath(rope, KidsGold, style = Stroke(size.width * 0.03f, join = StrokeJoin.Round))
    drawOval(KidsTrunk, top - Offset(0f, -size.height * 0.02f), skin)
    drawOval(KidsLight, top, skin)
    drawOval(colour, top, skin, style = Stroke(size.width * 0.035f))
}

@Composable
internal fun SoundsStop(travels: Travels, look: Look) {
    var sounds by remember { mutableStateOf(MusicMeadow.sameSounds(travels.step(Game.LISTEN), Random)) }
    var again by remember { mutableIntStateOf(0) }
    val practice = LocalPractice.current
    val curtain = rememberLively()
    var heard by remember { mutableStateOf(false) }
    LaunchedEffect(sounds.nth, again, practice.asked, travels.language) {
        val hidden = sounds.asked ?: return@LaunchedEffect
        heard = false
        travels.settles(if (sounds.nth == 0 && again == 0) AFTER_THE_WORD_MS else AFTER_A_WORD_MS)
        curtain.touch()
        travels.plays(hidden.sounds.song(A_CALL))
        heard = true
    }
    fun choose(one: Instrument) {
        if (sounds.done) return
        val next = sounds.choose(one)
        travels.tell(listOf(one.word.value).takeIf { next != sounds }.orEmpty(), one.song(A_CALL))
        travels.tells(if (next == sounds) Happening.SomethingElse else Happening.Right)
        if (next.done) practice.done(Act.ALIKE)
        if (next == sounds) {
            practice.missed()
            again++
        }
        sounds = next
    }
    WholeStop(
        travels = travels,
        look = look,
        asked = "music",
        done = sounds.done,
        asks = { again++ },
        ground = { GroundAt(Place.MEADOW, look) },
    ) { board ->
        val found = sounds.asks.take(sounds.nth).map { it.sounds }
        Behind(board, curtain, open = sounds.done, look) {
            if (sounds.done) travels.sounds(Noise.CHIME) else again++
        }
        found.forEachIndexed { nth, one ->
            val side = board.share(0.17f)
            val place = Modifier.standing(board, side) { Dot(0.14f, 0.3f + 0.2f * nth) }
            key(one) { Hopping(one.drawn, side, now = true, look, place) }
        }
        val among = (sounds.asked ?: sounds.asks.last()).among
        val share = minOf(0.36f, 0.92f * board.wide / board.side / among.size)
        among.forEachIndexed { nth, one ->
            val side = board.share(share)
            key(sounds.nth, one) {
                Greeting(
                    drawn = one.drawn,
                    side = side,
                    spoken = Words.written(travels.clip(one.word.value)),
                    tag = "$KIDS_SOUND_TAG${one.name.lowercase()}",
                    clock = look.clock,
                    onTouch = { choose(one) },
                    modifier = Modifier.standing(board, side) { Dot((nth + 0.5f) / among.size, 0.98f) },
                    seed = nth,
                )
            }
        }
        val asked = sounds.asked ?: return@WholeStop
        val at = Dot((asked.among.indexOf(asked.sounds) + 0.5f) / asked.among.size, 0.98f)
        val middle = board.middleOf(at, share)
        val tag = "$KIDS_SOUND_TAG${asked.sounds.name.lowercase()}"
        val around = Ringed(at, board.share(share), thing = tag)
        Helping(sounds.nth, board, middle, middle, Act.ALIKE, around, ready = heard) { choose(asked.sounds) }
    }
}

@Composable
private fun Behind(board: Board, curtain: Lively, open: Boolean, look: Look, onTouch: () -> Unit) {
    val side = board.share(0.46f)
    val spoken = stringResource(R.string.kids_hear_again)
    Struck(spoken, KIDS_CURTAIN_TAG, onTouch, Modifier.standing(board, side) { Dot(0.5f, 0.58f) }) {
        val moves = Modifier.graphicsLayer {
            rotationZ = sin(curtain.at * 40f) * (1f - curtain.at) * 5f
        }
        Spacer(Modifier.fillMaxSize().then(moves).drawBehind { stage(open) })
        if (!open) {
            Drawn("👂", side * 0.4f, Modifier.align(Alignment.Center))
        } else {
            val dances = Modifier.align(BiasAlignment(0f, 0.2f)).posed {
                val seconds = look.clock.floatValue
                poseOf(Manner.HOP, seconds * 0.5f % 1f * 0.999f, seconds, seed = 0)
            }
            Drawn("🎵", side * 0.4f, dances)
        }
    }
}

private fun DrawScope.stage(open: Boolean) {
    val share = if (open) 0.16f else 0.5f
    val high = size.height * 0.92f
    drawRect(KidsShade, Offset(0f, size.height * 0.06f), Size(size.width, high), alpha = if (open) 0.5f else 0.9f)
    listOf(0f, 1f - share).forEach { left ->
        repeat(4) { nth ->
            val wide = size.width * share / 4
            val at = Offset(size.width * left + wide * nth, size.height * 0.06f)
            drawRect(KidsBridge[nth % 2], at, Size(wide + 1f, high))
        }
    }
    drawRect(KidsGold, Offset(-size.width * 0.04f, 0f), Size(size.width * 1.08f, size.height * 0.09f))
    drawOval(KidsShade, Offset(0f, size.height * 0.95f), Size(size.width, size.height * 0.07f), alpha = 0.25f)
}

private val DRUMS = listOf(KidsPaints[0], KidsPaints[3])
internal val A_CALL = listOf(0, 1, 0)
internal const val KIDS_DRUM_TAG = "kids-drum-"
internal const val KIDS_CURTAIN_TAG = "kids-curtain"
internal const val KIDS_SOUND_TAG = "kids-sound-"
private const val AFTER_THE_WORD_MS = 1_500L
private const val AFTER_A_WORD_MS = 1_300L
private const val AFTER_A_BEAT_MS = 800L
private const val BEAT_MS = 450L
