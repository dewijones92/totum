@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.kids.Act
import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.kids.Face
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.kids.KidsVoice
import com.dewijones92.totum.kids.Luggage
import com.dewijones92.totum.kids.Noise
import com.dewijones92.totum.kids.Passenger
import com.dewijones92.totum.kids.Reward
import com.dewijones92.totum.theme.KidsCloud
import com.dewijones92.totum.theme.KidsEveningCloud
import com.dewijones92.totum.theme.KidsEveningSky
import com.dewijones92.totum.theme.KidsGold
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsMapIsland
import com.dewijones92.totum.theme.KidsMapSand
import com.dewijones92.totum.theme.KidsMapSea
import com.dewijones92.totum.theme.KidsMeadowNear
import com.dewijones92.totum.theme.KidsMeadowSky
import com.dewijones92.totum.theme.KidsMountain
import com.dewijones92.totum.theme.KidsMountainFar
import com.dewijones92.totum.theme.KidsRainbow
import com.dewijones92.totum.ui.common.rememberAnimatorScale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun FlightStop(travels: Travels, look: Look, voice: KidsVoice) {
    val scope = rememberCoroutineScope()
    val flight = remember { Flight(scope) }
    val luggage = travels.voyage.luggage
    val moves = rememberAnimatorScale() > 0f
    LaunchedEffect(Unit) {
        travels.say("aeroplane")
        flight.flies(moves)
        travels.settles(STANDS_MS * 3)
        travels.finish(luggage)
    }
    Below { flight.flown }
    val nearsLand by remember { derivedStateOf { flight.flown >= GOES_ON_AT } }
    val isReadAloud = rememberScreenReader()
    val mayGoOn = nearsLand || isReadAloud
    LaunchedEffect(mayGoOn) { if (mayGoOn) Diag.log(KidsCorner.TAG, "the flight shows the way on") }
    val company = LocalCompany.current
    val goOn = WayOn(go = { travels.finish(luggage, drivesOn = company.stays) }).takeIf { mayGoOn }
    StopScreen(travels, look, voice, "aeroplane", onDone = goOn, clearOf = roomForAWhale(look.room)) {
        OnABoard { board ->
            val practice = LocalPractice.current
            PlaneRewardsTrail(LocalRewards.current, look.clock, remember { starPath() })
            Plane(board, flight, luggage, look) {
                travels.say("aeroplane", after = Noise.CHIME)
                flight.loops()
                flight.touched(practice)
            }
            MetOnTheWay(board, travels, { flight.flown }) { flight.touched(practice) }
        }
    }
}

@Composable
private fun Plane(board: Board, flight: Flight, luggage: Luggage, look: Look, onTouch: () -> Unit) {
    val side = board.share(PLANE)
    val rewards = LocalRewards.current
    val spoken = stringResource(R.string.kids_a_plane)
    Box(
        Modifier
            .standing(board, side) { PLANE_AT }
            .swelling(KIDS_PLANE_TAG)
            .graphicsLayer {
                val bobs = sin(look.clock.floatValue * 1.3f)
                val up = (1f - cos(flight.looped * 2 * PI.toFloat())) / 2
                translationY = size.height * (bobs * 0.02f + leaning(flight.flown) * 0.012f - up * 0.14f)
                rotationZ = bobs * 1.4f + leaning(flight.flown) - 360f * flight.looped
                scaleX = 1f - 0.3f * up
                scaleY = scaleX
            }
            .testTag(KIDS_PLANE_TAG)
            .semantics { contentDescription = spoken }
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) { onTouch() },
    ) {
        Drawn("plane", side)
        if (Reward.GOLDEN_WHEEL in rewards) PlaneStarEmblem(side, remember { starPath() })
        Windows(luggage.friends, side, rewards)
        Pilot(side, look.clock)
    }
    val middle = board.middleOf(PLANE_AT, PLANE * 1.08f)
    val around = Ringed(middle, side * 0.98f, side * 0.6f, stands = false, thing = KIDS_PLANE_TAG, round = 0.28f)
    Helping(flight.met, board, middle, middle, Act.WHALES, around, onlyAsked = flight.met, help = onTouch)
}

internal class Flight(private val scope: CoroutineScope) {
    private val way = Animatable(0f)
    private val round = Animatable(0f)
    val flown: Float get() = way.value
    val looped: Float get() = round.value
    var met by mutableStateOf(false)
        private set

    suspend fun flies(moves: Boolean) {
        if (moves) {
            way.animateTo(1f, tween(FLIES_MS, easing = LinearEasing))
            return
        }
        Meeting.TIMES.forEach {
            way.snapTo(it)
            delay(FLIES_MS.toLong() / Meeting.TIMES.size)
        }
    }

    fun loops() {
        if (round.isRunning) return
        scope.launch {
            round.animateTo(1f, tween(LOOPS_MS, easing = FastOutSlowInEasing))
            round.snapTo(0f)
        }
    }

    fun touched(practice: Practice) {
        if (!met) practice.done(Act.WHALES)
        met = true
    }
}

private fun leaning(at: Float): Float = when {
    at < 0.12f -> -9f * (1f - at / 0.12f)
    at > 0.88f -> 8f * (at - 0.88f) / 0.12f
    else -> 0f
}

@Composable
private fun PlaneRewardsTrail(rewards: Set<Reward>, clock: FloatState, star: Path) {
    if (Reward.STAR_TRAIL !in rewards && Reward.RAINBOW_STEAM !in rewards) return
    Spacer(
        Modifier.fillMaxSize().drawBehind {
            val unit = unitOf(size)
            val tail = Offset(size.width * 0.18f, size.height * 0.44f)
            if (Reward.RAINBOW_STEAM in rewards) {
                KidsRainbow.forEachIndexed { nth, colour ->
                    val y = tail.y + (nth - 2.5f) * unit * 0.032f
                    drawLine(
                        color = colour,
                        start = Offset(0f, y),
                        end = Offset(tail.x, y),
                        strokeWidth = unit * 0.026f,
                        cap = StrokeCap.Round,
                        alpha = 0.65f,
                    )
                }
            }
            if (Reward.STAR_TRAIL in rewards) {
                drawStarTrail(tail, -size.width * 0.22f, unit * 0.25f, clock.floatValue, star)
            }
        },
    )
}

@Composable
private fun BoxScope.PlaneStarEmblem(side: Dp, star: Path) = Spacer(
    Modifier
        .align(BiasAlignment(-0.56f, -0.34f))
        .size(side * 0.12f)
        .drawBehind { placed(star, center, size.minDimension * 0.44f, KidsGold) },
)

@Composable
private fun BoxScope.Windows(friends: List<Passenger>, side: Dp, rewards: Set<Reward>) {
    val hasDriver = LocalDriver.current.driver.face != Face.NOBODY
    if (hasDriver) {
        DriverInWindow(
            side = side * 0.17f,
            tag = KIDS_PLANE_DRIVER_TAG,
            modifier = Modifier.align(BiasAlignment(DRIVER_WINDOW, -0.12f)),
            golden = rewards.isNotEmpty(),
        )
    }
    val slots = if (hasDriver) PASSENGER_WINDOWS else WINDOWS
    friends.zip(slots).forEach { (friend, across) ->
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .align(BiasAlignment(across, -0.12f))
                .size(side * 0.14f)
                .background(KidsMeadowSky[1], CircleShape)
                .border(side * 0.012f, KidsLight, CircleShape),
        ) { Drawn(friend.drawn, side * 0.11f) }
    }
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
private val PASSENGER_WINDOWS = listOf(0.18f, -0.13f, -0.42f)
private const val DRIVER_WINDOW = 0.49f
private const val PILOT = 0.82f
internal const val KIDS_PLANE_TAG = "kids-plane"
private const val SEA_LEVEL = 0.72f
private const val AWAY = 4f
private const val WAVES = 9
private const val FLIES_MS = 22_000
private const val LOOPS_MS = 1_500
private const val GOES_ON_AT = 0.5f
private const val PLANE = 0.86f
private val PLANE_AT = Dot(0.5f, 0.84f)
