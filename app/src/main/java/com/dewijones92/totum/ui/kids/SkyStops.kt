@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.kids.Act
import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.kids.Game
import com.dewijones92.totum.kids.Noise
import com.dewijones92.totum.kids.SeaAndSky
import com.dewijones92.totum.kids.Words
import com.dewijones92.totum.kids.mango.Happening
import com.dewijones92.totum.theme.KidsGold
import com.dewijones92.totum.theme.KidsInk
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsRainbow
import com.dewijones92.totum.theme.KidsStarDim
import com.dewijones92.totum.theme.KidsSun
import kotlinx.coroutines.delay
import kotlin.math.sin
import kotlin.random.Random

@Composable
internal fun RingsStop(travels: Travels, look: Look) {
    var rings by remember { mutableStateOf(SeaAndSky.rings(travels.step(Game.FIND), Random)) }
    var height by remember { mutableFloatStateOf(0.5f) }
    var goesThrough by remember { mutableStateOf(false) }
    val practice = LocalPractice.current
    fun fly(to: Float) {
        height = to.coerceIn(0.12f, 0.88f)
        if (goesThrough) return
        val next = rings.fly(height)
        if (next == rings) return
        rings = next
        travels.count(next.through, after = Noise.CHIME)
        travels.tells(Happening.InPlace)
        if (next.done) practice.done(Act.STEER)
    }
    LaunchedEffect(rings.through) {
        goesThrough = rings.through > 0
        delay(GOES_THROUGH_MS.toLong())
        goesThrough = false
        travels.settles()
        if (rings.through > 0) fly(height)
    }
    val flown by animateFloatAsState(height, label = "the plane climbs")
    WholeStop(travels, look, "aeroplane", rings.done, ground = { Sea(look, from = 0.84f) }) { board ->
        val round = board.share(0.36f)
        rings.heights.forEachIndexed { nth, high ->
            if (nth in rings.through - 1..rings.through) {
                key(nth) { Ring(board, high, nth, passed = nth < rings.through) }
            }
        }
        val side = board.share(0.36f)
        Box(
            Modifier
                .standing(board, side) { Dot(PLANE_AT, flown + 0.18f * board.side / board.high) }
                .testTag(KIDS_HERO_TAG)
                .graphicsLayer { rotationZ = sin(look.clock.floatValue * 1.4f) * 3f },
        ) { Drawn("plane", side) }
        rings.heights.indices.forEach { nth ->
            if (nth < rings.through) {
                val star = round * 0.3f
                Drawn("⭐", star, Modifier.standing(board, star) { Dot(0.08f + 0.1f * nth, 0.12f) })
            }
        }
        val spoken = Words.written(travels.clip("aeroplane"))
        fun help() {
            goesThrough = false
            rings.asked?.let(::fly)
        }
        Followed(board, KIDS_HEIGHT_TAG, spoken, onTouch = ::help) { _, to -> fly(to.y / board.high) }
        val asked = rings.asked ?: return@WholeStop
        val plane = Ringed(Dot(PLANE_AT, height), side, stands = false)
        Helping(rings.through, board, Dot(PLANE_AT, height), Dot(PLANE_AT, asked), Act.STEER, plane) { help() }
    }
}

@Composable
private fun Ring(board: Board, high: Float, nth: Int, passed: Boolean) {
    val flies = remember { Animatable(0f) }
    LaunchedEffect(passed) {
        flies.animateTo(if (passed) 2f else 1f, tween(GOES_THROUGH_MS, easing = FastOutSlowInEasing))
    }
    Spacer(
        Modifier.fillMaxSize().drawBehind {
            val at = flies.value
            val across = if (at <= 1f) 1.2f - (1.2f - RING_AT) * at else RING_AT - (RING_AT - PLANE_AT) * (at - 1f)
            val middle = board.spot(Dot(across, high))
            val tall = board.side * 0.3f
            val ring = Size(tall * 0.62f, tall)
            val corner = middle - Offset(ring.width / 2, ring.height / 2)
            val gone = 1f - (at - 1f).coerceAtLeast(0f)
            drawOval(KidsLight, corner, ring, alpha = gone, style = Stroke(tall * 0.17f))
            drawOval(KidsRainbow[nth % KidsRainbow.size], corner, ring, alpha = gone, style = Stroke(tall * 0.11f))
        },
    )
}

@Composable
internal fun StarsStop(travels: Travels, look: Look) {
    val ride = travels.voyage.ride
    var joining by remember { mutableStateOf(SeaAndSky.stars(travels.step(Game.COUNT), ride)) }
    val practice = LocalPractice.current
    val shows = SHOWN[ride.mod(SHOWN.size)]
    fun touch(star: Int) {
        val next = joining.touch(star)
        if (next == joining) {
            travels.say(numbered(minOf(joining.joined, joining.stars.lastIndex) + 1), after = Noise.NUDGE)
            practice.missed()
            return
        }
        travels.say(listOfNotNull(numbered(star + 1), shows.second.takeIf { next.done }), after = Noise.CHIME)
        travels.tells(Happening.InPlace)
        if (next.done) practice.done(Act.CONNECT)
        joining = next
    }
    val asked = if (joining.done) shows.second else "star"
    WholeStop(
        travels = travels,
        look = look,
        asked = asked,
        done = joining.done,
        ground = { GroundAt(Place.SEASIDE, look, night = true) },
    ) { board ->
        val sky = remember(board) { SkyIn(board) }
        Spacer(
            Modifier.fillMaxSize().drawBehind {
                val stars = joining.stars.map(sky::spot)
                joined(stars.take(joining.joined), whole = joining.done, board.side)
            },
        )
        if (joining.done) {
            val side = board.share(0.5f)
            Hopping(shows.first, side, now = true, look, Modifier.standing(board, side) { sky.middle(board) })
        }
        joining.stars.forEachIndexed { nth, at ->
            key(nth) { Star(board, board.dot(sky.spot(at)), nth, lit = nth < joining.joined, look) { touch(nth) } }
        }
        val next = joining.asked ?: return@WholeStop
        val at = board.dot(sky.spot(joining.stars[next]))
        val star = Ringed(at, maxOf(board.share(0.2f), 64.dp), stands = false, thing = "$KIDS_STAR_TAG$next")
        Helping(next, board, at, at, Act.CONNECT, star) { touch(next) }
    }
}

private class SkyIn(board: Board) {
    private val high = board.high * 0.7f
    private val wide = minOf(board.wide * 0.8f, high * 1.8f)
    private val room = Rect(Offset((board.wide - wide) / 2, board.high * 0.1f), Size(wide, high))

    fun spot(at: Dot): Offset = room.topLeft + Offset(at.x * room.width, at.y * room.height)

    fun middle(board: Board): Dot = board.dot(room.center + Offset(0f, board.side * 0.25f))
}

@Composable
private fun Star(board: Board, at: Dot, nth: Int, lit: Boolean, look: Look, onTouch: () -> Unit) {
    val side = maxOf(board.share(0.2f), 64.dp)
    val foot = Dot(at.x, at.y + with(LocalDensity.current) { side.toPx() } / 2 / board.high)
    val shape = remember { starPath() }
    Struck(numbered(nth + 1), "$KIDS_STAR_TAG$nth", onTouch, Modifier.standing(board, side) { foot }) { lively ->
        Spacer(
            Modifier.fillMaxSize().sparkling(lively).drawBehind {
                val twinkle = 1f + 0.06f * sin(look.clock.floatValue * 3f + nth)
                placed(shape, center, size.width * 0.46f * twinkle, KidsLight)
                placed(shape, center, size.width * 0.38f * twinkle, if (lit) KidsSun else KidsStarDim)
            },
        )
        Letters((nth + 1).toString(), side * 0.36f, Modifier.align(Alignment.Center), KidsInk)
    }
}

private fun DrawScope.joined(stars: List<Offset>, whole: Boolean, side: Float) {
    val line = if (whole) stars + stars.take(1) else stars
    line.zipWithNext().forEach { (from, to) ->
        drawLine(KidsLight, from, to, side * 0.022f, StrokeCap.Round, alpha = 0.6f)
        drawLine(KidsGold, from, to, side * 0.012f, StrokeCap.Round)
    }
}

private val SHOWN = listOf("🐟" to "fish", "⛵" to "boat", "❤️" to "heart")
internal const val KIDS_HEIGHT_TAG = "kids-height"
internal const val KIDS_STAR_TAG = "kids-star-"
private const val PLANE_AT = 0.27f
private const val RING_AT = 0.76f
private const val GOES_THROUGH_MS = 700
