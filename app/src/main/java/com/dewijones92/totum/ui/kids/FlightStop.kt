@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.kids.Flying
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.kids.KidsVoice
import com.dewijones92.totum.kids.Noise
import com.dewijones92.totum.kids.NoteCloud
import com.dewijones92.totum.kids.Passenger
import com.dewijones92.totum.kids.PianoKey
import com.dewijones92.totum.kids.Tune
import com.dewijones92.totum.kids.Words
import com.dewijones92.totum.theme.KidsCloud
import com.dewijones92.totum.theme.KidsEveningCloud
import com.dewijones92.totum.theme.KidsEveningSky
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsMapIsland
import com.dewijones92.totum.theme.KidsMapSand
import com.dewijones92.totum.theme.KidsMapSea
import com.dewijones92.totum.theme.KidsMeadowNear
import com.dewijones92.totum.theme.KidsMeadowSky
import com.dewijones92.totum.theme.KidsMountain
import com.dewijones92.totum.theme.KidsMountainFar
import com.dewijones92.totum.theme.KidsRainbow
import kotlinx.coroutines.delay
import kotlin.math.sin

private class InTheAir(tune: Tune) {
    private var flying = Flying.with(tune)
    val clouds: List<NoteCloud> = flying.clouds
    var high by mutableFloatStateOf(Flying.MIDDLE)
        private set
    var touched by mutableStateOf(emptySet<Int>())
        private set
    var finger: Float? = null

    fun on(flown: Float): PianoKey? {
        val wants = finger?.coerceIn(HIGHEST, LOWEST) ?: flying.copy(flown = flown).ahead()
        high += (wants - high) * FOLLOWS
        val next = flying.on(flown, high)
        val met = next.touched - flying.touched
        flying = next
        if (met.isEmpty()) return null
        touched = next.touched
        return clouds[met.last()].key
    }
}

@Composable
internal fun FlightStop(travels: Travels, look: Look, voice: KidsVoice) {
    var loaded by remember { mutableStateOf(false) }
    if (!loaded) return AirportStop(travels, look, voice) { loaded = true }
    MangoIsElsewhere { ByHand(travels, look, voice) }
}

@Composable
private fun ByHand(travels: Travels, look: Look, voice: KidsVoice) {
    val flown = remember { Animatable(0f) }
    val air = remember { InTheAir(Tune.of(travels.voyage.ride)) }
    val luggage = travels.voyage.luggage
    LaunchedEffect(Unit) {
        travels.say("aeroplane")
        flown.animateTo(1f, tween(FLIES_MS, easing = LinearEasing)) { air.on(value)?.let { travels.plays(it.sound) } }
        Diag.log(KidsCorner.TAG, "the plane met ${air.touched.size} of ${air.clouds.size} clouds")
        delay(STANDS_MS * 3)
        travels.finish(luggage)
    }
    Below { flown.value }
    StopScreen(travels, look, voice, "aeroplane", onDone = { travels.finish(luggage) }) {
        OnABoard { board ->
            NoteClouds(air) { flown.value }
            Spacer(Modifier.fillMaxSize().testTag(KIDS_SKY_TAG).steering(board, air))
            Whales(board, travels, look.clock) { flown.value }
            Plane(board, air, luggage.friends, look.clock) { flown.value }
        }
    }
}

private fun Modifier.steering(board: Board, air: InTheAir): Modifier = pointerInput(board) {
    awaitEachGesture {
        val down = awaitFirstDown()
        air.finger = down.position.y / board.high
        drag(down.id) { air.finger = it.position.y / board.high }
        air.finger = null
    }
}

@Composable
private fun Plane(board: Board, air: InTheAir, friends: List<Passenger>, clock: FloatState, flown: () -> Float) {
    val side = board.share(PLANE)
    Box(
        Modifier
            .standing(board, side) { Dot(0.5f, board.side * PLANE / 2 / board.high) }
            .graphicsLayer {
                val bobs = sin(clock.floatValue * 1.3f)
                translationY = air.high * board.high + size.height * bobs * 0.02f
                rotationZ = bobs * 1.4f + leaning(flown())
            }
            .testTag(KIDS_PLANE_TAG),
    ) {
        Drawn("plane", side)
        Windows(friends, side)
        Pilot(side, clock)
    }
}

@Composable
private fun NoteClouds(air: InTheAir, flown: () -> Float) {
    val cloud = remember { cloudPath() }
    Spacer(
        Modifier.fillMaxSize().drawBehind {
            val at = flown()
            val unit = size.minDimension
            air.clouds.forEachIndexed { nth, met ->
                val x = (0.5f + (met.met - at) * AWAY) * size.width
                if (x < -unit * 0.2f || x > size.width + unit * 0.2f) return@forEachIndexed
                val touched = nth in air.touched
                val middle = Offset(x, met.high * size.height)
                val colour = KidsRainbow[met.key.ordinal % KidsRainbow.size]
                placed(cloud, middle, unit * if (touched) 0.17f else 0.14f, if (touched) colour else KidsCloud, 0.95f)
                note(middle, unit * 0.05f, if (touched) KidsLight else colour)
            }
        },
    )
}

private fun DrawScope.note(at: Offset, wide: Float, colour: Color) {
    val head = Size(wide * 0.8f, wide * 0.6f)
    drawOval(colour, at + Offset(-wide * 0.6f, wide * 0.2f), head)
    val stem = at + Offset(wide * 0.14f, wide * 0.5f)
    val top = at + Offset(wide * 0.14f, -wide * 0.8f)
    drawLine(colour, stem, top, wide * 0.14f, StrokeCap.Round)
    drawLine(colour, top, top + Offset(wide * 0.42f, wide * 0.36f), wide * 0.16f, StrokeCap.Round)
}

private fun leaning(at: Float): Float = when {
    at < 0.12f -> -9f * (1f - at / 0.12f)
    at > 0.88f -> 8f * (at - 0.88f) / 0.12f
    else -> 0f
}

@Composable
private fun BoxScope.Windows(friends: List<Passenger>, side: Dp) = friends.zip(WINDOWS).forEach { (friend, across) ->
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .align(BiasAlignment(across, -0.12f))
            .size(side * 0.14f)
            .background(KidsMeadowSky[1], CircleShape)
            .border(side * 0.012f, KidsLight, CircleShape),
    ) { Drawn(friend.drawn, side * 0.11f) }
}

@Composable
private fun BoxScope.Pilot(side: Dp, clock: FloatState) = Box(
    Modifier
        .align(BiasAlignment(PILOT, -0.12f))
        .size(side * 0.14f)
        .clip(CircleShape)
        .background(KidsMeadowSky[1])
        .border(side * 0.012f, KidsLight, CircleShape),
) {
    val mascot = LocalMango.current ?: return@Box
    Spacer(
        Modifier.fillMaxSize().drawBehind {
            clock.floatValue
            standing(Offset(size.width * 0.5f, size.height * 2f), size.width * 2.6f) { mascot.draw(this, tiny = true) }
        },
    )
}

@Composable
private fun Below(flown: () -> Float) {
    val cloud = remember { cloudPath() }
    val castle = rememberPicture("castle")
    val temple = rememberPicture("temple")
    Spacer(
        Modifier.fillMaxSize().graphicsLayer().drawBehind {
            val at = flown()
            val unit = unitOf(size)
            val evening = ((at - 0.55f) / 0.45f).coerceIn(0f, 1f) * 0.8f
            val sky = KidsMeadowSky.zip(KidsEveningSky) { day, late -> lerp(day, late, evening) }
            drawRect(Brush.verticalGradient(sky, endY = size.height * SEA_LEVEL))
            CLOUDS.forEachIndexed { nth, (x, y, wide) ->
                val seen = Offset((x - at * 2.4f) * size.width, y * size.height)
                placed(cloud, seen, wide * unit, lerp(KidsCloud, KidsEveningCloud, evening), 0.9f - nth % 3 * 0.12f)
            }
            island(Offset((AWAY - at * AWAY + 0.62f) * size.width, size.height * SEA_LEVEL), unit, temple)
            drawRect(KidsMapSea, Offset(0f, size.height * SEA_LEVEL), Size(size.width, size.height))
            waves(at)
            shore(Offset((0.2f - at * AWAY) * size.width, size.height * SEA_LEVEL), unit, castle)
        },
    )
}

private fun DrawScope.island(foot: Offset, unit: Float, temple: ImageBitmap?) {
    if (foot.x > size.width * 1.7f) return
    peak(foot - Offset(unit * 0.4f, 0f), unit * 0.5f, unit * 0.42f, KidsMountainFar)
    peak(foot + Offset(unit * 0.42f, 0f), unit * 0.55f, unit * 0.5f, KidsMountainFar)
    peak(foot, unit * 0.7f, unit * 0.62f, KidsMountain)
    drawOval(KidsMapSand, foot - Offset(unit * 0.85f, unit * 0.05f), Size(unit * 1.7f, unit * 0.16f))
    drawOval(KidsMapIsland, foot - Offset(unit * 0.78f, unit * 0.06f), Size(unit * 1.56f, unit * 0.12f))
    temple?.let { picture(it, foot + Offset(unit * 0.18f, unit * 0.02f), unit * 0.24f) }
}

private fun DrawScope.shore(foot: Offset, unit: Float, castle: ImageBitmap?) {
    if (foot.x < -size.width) return
    drawOval(KidsMapSand, foot - Offset(unit * 1.1f, unit * 0.08f), Size(unit * 2.2f, unit * 0.5f))
    drawOval(KidsMeadowNear.first(), foot - Offset(unit * 1.02f, unit * 0.1f), Size(unit * 2.04f, unit * 0.4f))
    castle?.let { picture(it, foot, unit * 0.42f) }
}

private fun DrawScope.waves(at: Float) = repeat(WAVES) { nth ->
    val x = ((nth * 0.23f - at * (3f + nth % 3)).mod(1.2f) - 0.1f) * size.width
    val y = size.height * (SEA_LEVEL + 0.05f + 0.05f * (nth % 4))
    val wide = size.width * 0.06f
    drawRoundRect(KidsLight, Offset(x, y), Size(wide, wide * 0.1f), CornerRadius(wide * 0.05f), alpha = 0.45f)
}

@Composable
private fun Whales(board: Board, travels: Travels, clock: FloatState, flown: () -> Float) {
    val spoken = Words.written(travels.clip("whale"))
    val side = maxOf(board.share(0.26f), 72.dp)
    WHALES.forEachIndexed { nth, met ->
        key(nth) {
            Greeting(
                drawn = "🐳",
                side = side,
                spoken = spoken,
                tag = "$KIDS_WHALE_TAG$nth",
                clock = clock,
                onTouch = { travels.say("whale", after = Noise.SPLASH) },
                modifier = Modifier
                    .standing(board, side) { Dot(0.5f + (met - flown()) * AWAY, 0.97f) },
                seed = nth,
            )
        }
    }
}

private val CLOUDS = listOf(
    Triple(0.2f, 0.12f, 0.15f),
    Triple(0.75f, 0.24f, 0.11f),
    Triple(1.2f, 0.1f, 0.17f),
    Triple(1.7f, 0.27f, 0.12f),
    Triple(2.2f, 0.13f, 0.15f),
    Triple(2.7f, 0.22f, 0.13f),
    Triple(3.2f, 0.1f, 0.14f),
)
private val WINDOWS = listOf(0.49f, -0.13f, 0.18f)
private const val PILOT = 0.82f
private val WHALES = listOf(0.34f, 0.66f)
internal const val KIDS_PLANE_TAG = "kids-plane"
internal const val KIDS_SKY_TAG = "kids-sky"
internal const val KIDS_WHALE_TAG = "kids-whale-"
private const val SEA_LEVEL = 0.72f
private const val AWAY = 4f
private const val WAVES = 9
private const val FLIES_MS = 24_000
private const val PLANE = 0.62f
private const val HIGHEST = 0.16f
private const val LOWEST = 0.8f
private const val FOLLOWS = 0.09f
