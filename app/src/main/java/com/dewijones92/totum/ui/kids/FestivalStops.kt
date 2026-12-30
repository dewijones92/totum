@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import com.dewijones92.totum.kids.Act
import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.kids.Festival
import com.dewijones92.totum.kids.Instrument
import com.dewijones92.totum.kids.Noise
import com.dewijones92.totum.kids.RainbowRide
import com.dewijones92.totum.kids.Words
import com.dewijones92.totum.kids.mango.Happening
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsRainbow
import com.dewijones92.totum.theme.KidsSun
import com.dewijones92.totum.theme.KidsWheel
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun RainbowStop(travels: Travels, look: Look) {
    var ride by remember { mutableStateOf(RainbowRide()) }
    val practice = LocalPractice.current
    fun now(next: RainbowRide) {
        if (next == ride) return
        val boards = Festival.GUESTS.getOrNull(next.aboard - 1)?.takeIf { next.aboard > ride.aboard }
        val said = listOfNotNull(boards?.word?.value, "rainbow".takeIf { next.done })
        if (said.isNotEmpty()) travels.say(said, after = Noise.TOOT)
        if (boards != null) travels.tells(Happening.InPlace)
        if (next.done) practice.done(Act.CLIMB)
        ride = next
    }
    WholeStop(travels, look, "rainbow", ride.done, ground = { GroundAt(Place.MEADOW, look) }) { board ->
        val sky = remember(board) { BowIn(board) }
        WholeBow(sky)
        Festival.GUESTS.forEachIndexed { nth, guest ->
            val aboard = nth < ride.aboard
            val share = if (aboard) ride.along - WAGON * (nth + 1) else (nth + 1f) / (RainbowRide.GUESTS + 1)
            key(nth) {
                Rides(board, sky, share.coerceAtLeast(0f), aboard, nth) { Hopping(guest.drawn, it, aboard, look) }
            }
        }
        Rides(board, sky, ride.along, aboard = false, nth = 0, Modifier.testTag(KIDS_HERO_TAG)) { side ->
            val right = Modifier.graphicsLayer { scaleX = -1f }
            Hopping("🚂", side * 1.25f, now = false, look, right, noise = Noise.TOOT)
        }
        if (ride.done) return@WholeStop
        val spoken = Words.written(travels.clip("train"))
        Followed(board, KIDS_BOW_TAG, spoken, onTouch = { now(ride.onward()) }) { _, to ->
            now(ride.to(sky.share(to)))
        }
        val from = board.dot(sky.at(ride.along))
        val to = board.dot(sky.at(ride.onward().along))
        Helping(ride.aboard, board, from, to, Act.CLIMB, Ringed(from, board.share(TRAIN))) { now(ride.onward()) }
    }
}

private class BowIn(board: Board) {
    private val high = minOf(board.high * 0.74f, board.wide * 0.6f)
    private val wide = minOf(board.wide * 0.84f, high * 2.7f)
    private val corner = Offset((board.wide - wide) / 2, board.high * 0.97f - high)
    val bow = Rect(corner, Size(wide, high * 2))

    fun at(share: Float): Offset = tipOf(bow, share)

    fun share(finger: Offset): Float {
        val from = finger - bow.center
        val angle = atan2(from.y / bow.height, from.x / bow.width)
        return when {
            angle <= 0f -> 1f + angle / PI.toFloat()
            from.x < 0f -> 0f
            else -> 1f
        }
    }
}

@Composable
private fun WholeBow(sky: BowIn) = Spacer(
    Modifier.fillMaxSize().graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
        .drawBehind { rainbow(sky.bow, WHOLE) },
)

@Composable
private fun Rides(
    board: Board,
    sky: BowIn,
    along: Float,
    aboard: Boolean,
    nth: Int,
    modifier: Modifier = Modifier,
    content: @Composable (Dp) -> Unit,
) {
    val side = board.share(TRAIN)
    val leans = Modifier.graphicsLayer { rotationZ = (along - 0.5f) * LEANS }
    val place = Modifier.standing(board, side) { board.dot(sky.at(along)) }
    Box(place.then(modifier).then(leans), Alignment.BottomCenter) {
        content(side * if (aboard) 0.8f else 1f)
        if (aboard) Spacer(Modifier.fillMaxSize().drawBehind { wagon(nth) })
    }
}

private fun DrawScope.wagon(nth: Int) {
    val body = Size(size.width * 0.94f, size.height * 0.34f)
    val corner = Offset(size.width * 0.03f, size.height * 0.58f)
    drawRoundRect(KidsRainbow[nth % KidsRainbow.size], corner, body, CornerRadius(size.width * 0.08f))
    val stripe = Size(body.width, body.height * 0.14f)
    drawRect(KidsLight, corner + Offset(0f, body.height * 0.42f), stripe, alpha = 0.8f)
    listOf(0.26f, 0.74f).forEach { x ->
        drawCircle(KidsWheel, size.width * 0.1f, Offset(size.width * x, size.height * 0.92f))
    }
}

private class Firework(val at: Dot, val nth: Int)

@Composable
internal fun FireworksStop(travels: Travels, look: Look) {
    val melody = travels.voyage.ownTune
    var fired by remember { mutableStateOf(emptyList<Firework>()) }
    val done = fired.size >= Festival.FIREWORKS
    val practice = LocalPractice.current
    fun fire(at: Dot) {
        val nth = (fired.lastOrNull()?.nth ?: -1) + 1
        travels.plays(Instrument.PIANO.note(melody[nth % melody.size]))
        if (!done) travels.tells(Happening.InPlace)
        fired = (fired + Firework(at, nth)).takeLast(MOST_AT_ONCE)
        if (nth + 1 == Festival.FIREWORKS) practice.done(Act.LIGHT)
    }
    WholeStop(
        travels = travels,
        look = look,
        asked = "star",
        done = done,
        ends = {
            travels.tell(listOf("well-done", "happy-birthday"), after = Instrument.PIANO.song(melody))
            delay(ENDS_MS)
        },
        ground = { GroundAt(Place.MEADOW, look, night = true) },
    ) { board ->
        val sky = remember(board) { BowIn(board) }
        WholeBow(sky)
        Spacer(
            Modifier.fillMaxSize().drawBehind {
                val from = Offset(-size.width * 0.04f, size.height * 0.5f)
                lanterns(from, Offset(size.width * 1.04f, from.y), board.side * 0.12f, 9, board.side * 0.05f)
            },
        )
        fired.forEach { one -> key(one.nth) { Bursts(board, one, look) } }
        Everything(board, travels, look, dances = done)
        Followed(
            board = board,
            tag = KIDS_NIGHT_SKY_TAG,
            spoken = Words.written(travels.clip("star")),
            onTouch = { fire(SPOTS[((fired.lastOrNull()?.nth ?: -1) + 1) % SPOTS.size]) },
        ) { from, to -> if (from == to) fire(board.dot(to)) }
        if (done) return@WholeStop
        val at = SPOTS[fired.size % SPOTS.size]
        Helping(fired.size, board, at, at, Act.LIGHT, Ringed(at, board.share(0.2f), stands = false)) { fire(at) }
    }
}

@Composable
private fun Everything(board: Board, travels: Travels, look: Look, dances: Boolean) {
    val cake = travels.voyage.lastCake
    MADE.forEachIndexed { nth, (drawn, at) ->
        val side = board.share(if (drawn == "castle") 0.34f else 0.22f)
        val place = Modifier.standing(board, side) { at }
        val hops = Modifier.graphicsLayer {
            if (dances) translationY = -size.height * 0.14f * abs(sin(look.clock.floatValue * 4f + nth))
        }
        key(drawn) {
            if (drawn == "🎂" && cake != null) {
                CakeOnAPlate(cake, place.then(hops))
            } else {
                Drawn(drawn, side, place.then(hops))
            }
        }
    }
}

@Composable
private fun Bursts(board: Board, one: Firework, look: Look) {
    val out = remember { Animatable(0f) }
    LaunchedEffect(Unit) { out.animateTo(1f, tween(BURSTS_MS, easing = LinearOutSlowInEasing)) }
    val shape = remember { starPath() }
    val colour = KidsRainbow[one.nth % KidsRainbow.size]
    Spacer(
        Modifier.fillMaxSize().drawBehind {
            val at = out.value
            val middle = board.spot(one.at)
            val twinkles = 0.75f + 0.25f * sin(look.clock.floatValue * 5f + one.nth)
            drawCircle(colour, board.side * 0.2f * at, middle, alpha = 0.18f)
            repeat(RAYS) { ray ->
                val angle = ray * 2 * PI.toFloat() / RAYS
                val way = Offset(cos(angle), sin(angle))
                repeat(3) { ring ->
                    val reach = board.side * (0.07f + 0.065f * ring) * at
                    val round = board.side * (0.008f + 0.004f * ring)
                    drawCircle(if (ring == 1) KidsLight else colour, round, middle + way * reach, alpha = twinkles)
                }
            }
            placed(shape, middle, board.side * 0.05f * at, KidsSun)
        },
    )
}

private const val MOST_AT_ONCE = 10
private val WHOLE = List(KidsRainbow.size) { 1f }
private val SPOTS = listOf(
    Dot(0.5f, 0.2f),
    Dot(0.24f, 0.3f),
    Dot(0.76f, 0.3f),
    Dot(0.38f, 0.14f),
    Dot(0.64f, 0.14f),
    Dot(0.14f, 0.16f),
)
private val MADE = listOf(
    "castle" to Dot(0.16f, 0.86f),
    "🦕" to Dot(0.86f, 0.84f),
    "🎸" to Dot(0.32f, 0.97f),
    "🎂" to Dot(0.52f, 0.98f),
    "🐳" to Dot(0.7f, 0.98f),
)
internal const val KIDS_BOW_TAG = "kids-bow"
internal const val KIDS_NIGHT_SKY_TAG = "kids-night-sky"
private const val TRAIN = 0.16f
private const val WAGON = 0.075f
private const val LEANS = 110f
private const val RAYS = 12
private const val BURSTS_MS = 900
private const val ENDS_MS = 3_400L
