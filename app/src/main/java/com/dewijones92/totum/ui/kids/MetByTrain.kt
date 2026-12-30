@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import com.dewijones92.totum.kids.Noise
import com.dewijones92.totum.kids.Words
import com.dewijones92.totum.theme.KidsInk
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsSeasideSea
import com.dewijones92.totum.theme.KidsStone
import com.dewijones92.totum.theme.KidsTrunk
import kotlin.math.PI
import kotlin.math.sin

@Composable
internal fun OnTrack.passedBy(nth: Int, ms: Int): State<Float> = animateFloatAsState(
    targetValue = if (track.driving.met > nth) 1f else 0f,
    animationSpec = tween(ms, easing = LinearEasing),
    label = "the train has met it",
)

@Composable
internal fun SomeoneOnTheWay(on: OnTrack, nth: Int, side: Dp, modifier: Modifier = Modifier) {
    val who = on.track.driving.ride.meets[nth].who
    val word = who.word.value
    Greeting(
        drawn = who.drawn,
        side = side,
        spoken = Words.written(on.travels.clip(word)),
        tag = "$KIDS_MET_TAG$nth",
        clock = on.look.clock,
        onTouch = {
            val driving = on.track.driving
            if (driving.met == nth) driving.calledOn() else on.travels.say(word, after = Noise.POP)
        },
        modifier = modifier,
        seed = nth,
    )
}

@Composable
internal fun Sleeper(on: OnTrack, nth: Int) {
    val track = on.track
    val met = track.driving.ride.meets[nth]
    val awake by on.passedBy(nth, WAKES_MS)
    val side = track.dp(0.95f)
    val clock = on.look.clock
    SomeoneOnTheWay(
        on,
        nth,
        side,
        Modifier.beside(track, side) { track.across(met) }.graphicsLayer {
            val leaps = sin(awake * PI.toFloat())
            translationY = -track.unit * (0.2f * awake + 0.5f * leaps)
            transformOrigin = TransformOrigin(0.5f, 1f)
            scaleY = 1f - (1f - awake) * (0.22f + 0.03f * sin(clock.floatValue * 1.8f))
            rotationZ = (1f - awake) * 12f
        },
    )
    if (awake < 0.1f) {
        Spacer(
            Modifier.fillMaxSize().passing { track.across(met) }.drawBehind {
                repeat(3) { drawZ(it, clock.floatValue, track) }
            },
        )
    }
}

private fun DrawScope.drawZ(nth: Int, seconds: Float, track: Track) {
    val risen = (seconds * 0.3f + nth / 3f) % 1f
    val wide = track.unit * (0.1f + 0.14f * risen)
    val at = Offset(track.unit * (0.28f + 0.35f * risen), track.rail - track.unit * (0.85f + 0.6f * risen))
    val letter = Path().apply {
        moveTo(at.x, at.y)
        lineTo(at.x + wide, at.y)
        lineTo(at.x, at.y + wide)
        lineTo(at.x + wide, at.y + wide)
    }
    val shows = (1f - risen) * minOf(1f, risen * 6f)
    listOf(KidsInk to 0.075f, KidsLight to 0.04f).forEach { (colour, thick) ->
        val line = Stroke(track.unit * thick, cap = StrokeCap.Round, join = StrokeJoin.Round)
        drawPath(letter, colour, alpha = shows, style = line)
    }
}

@Composable
internal fun AHalt(on: OnTrack, nth: Int) {
    val track = on.track
    val met = track.driving.ride.meets[nth]
    val unit = track.unit
    val across = { track.across(met) }
    Spacer(
        Modifier.fillMaxSize().passing(across).drawBehind {
            val top = track.rail - unit * PLATFORM
            val stone = Brush.verticalGradient(KidsStone, startY = top, endY = track.rail)
            drawRoundRect(KidsTrunk, Offset(-1.17f * unit, top - 1.35f * unit), Size(0.08f * unit, 1.4f * unit))
            val slab = Size(3f * unit, PLATFORM * unit)
            drawRoundRect(stone, Offset(-1.5f * unit, top), slab, CornerRadius(unit * 0.08f))
            drawRect(KidsLight, Offset(-1.5f * unit, top + 0.05f * unit), Size(3f * unit, 0.05f * unit), alpha = 0.7f)
        },
    )
    val flag = track.dp(0.9f)
    Box(Modifier.beside(track, flag, along = -0.68f, up = PLATFORM + 0.52f, across = across)) {
        WavingFlag(on.travels.language, track.dp(0.56f))
    }
    if (track.driving.met <= nth) {
        val side = track.dp(0.95f)
        SomeoneOnTheWay(on, nth, side, Modifier.beside(track, side, up = PLATFORM - 0.03f, across = across))
    }
}

@Composable
internal fun Lake(on: OnTrack, nth: Int) {
    val track = on.track
    val met = track.driving.ride.meets[nth]
    Spacer(
        Modifier.fillMaxSize().passing { track.across(met) - RIVER * track.board.wide }.drawBehind {
            river(riverPath(size), KidsSeasideSea, duck = null)
            bridge(track.rail, on.land.track)
        },
    )
}

@Composable
internal fun Swimmer(on: OnTrack, nth: Int) {
    val track = on.track
    val met = track.driving.ride.meets[nth]
    val leapt by on.passedBy(nth, LEAPS_MS)
    val side = track.dp(0.8f)
    val place = Modifier.beside(track, side, along = -0.3f, up = -0.85f) { track.across(met) }.graphicsLayer {
        translationY = -track.unit * 0.9f * sin(leapt * PI.toFloat())
        rotationZ = 26f * sin(leapt * 2f * PI.toFloat())
    }
    SomeoneOnTheWay(on, nth, side, place)
    Splash(track, leapt, down = 0.75f) { track.across(met) }
}

@Composable
internal fun Puddle(on: OnTrack, nth: Int) {
    val track = on.track
    val met = track.driving.ride.meets[nth]
    val splashed by on.passedBy(nth, SPLASHES_MS)
    val unit = track.unit
    val across = { track.across(met) }
    Spacer(
        Modifier.fillMaxSize().passing(across).drawBehind {
            val pool = Size(unit * 2.3f, unit * 0.36f)
            val at = Offset(-pool.width / 2, track.rail + unit * 0.02f)
            drawOval(Brush.verticalGradient(KidsSeasideSea, at.y, at.y + pool.height), at, pool)
            drawOval(KidsLight, at + Offset(pool.width * 0.2f, pool.height * 0.2f), pool * 0.3f, alpha = 0.4f)
        },
    )
    val side = track.dp(0.62f)
    SomeoneOnTheWay(on, nth, side, Modifier.beside(track, side, along = -0.85f, up = -0.3f, across = across))
    Splash(track, splashed, down = 0.1f, across)
}

@Composable
private fun Splash(track: Track, share: Float, down: Float, across: () -> Float) {
    if (share <= 0f || share >= 1f) return
    Spacer(
        Modifier.fillMaxSize().passing(across).drawBehind {
            repeat(DROPS) { nth ->
                val away = (nth - (DROPS - 1) / 2f) / DROPS
                val high = (4f * share * (1f - share)) * (1.5f - away * away * 3f)
                val at = Offset(away * share * 4.2f, down - high) * track.unit + Offset(0f, track.rail)
                drawCircle(KidsSeasideSea.first(), track.unit * (0.06f + 0.03f * (nth % 3)), at, 1f - share * share)
            }
        },
    )
}

@Composable
internal fun Flock(on: OnTrack, nth: Int) {
    val track = on.track
    val who = track.driving.ride.meets[nth].who
    val picture = rememberPicture(who.drawn)
    var touched by remember { mutableStateOf(false) }
    val flown by animateFloatAsState(
        targetValue = if (touched || track.driving.met > nth) 1f else 0f,
        animationSpec = tween(FLIES_UP_MS, easing = LinearEasing),
        label = "they fly up",
    )
    val word = who.word.value
    val spoken = Words.written(on.travels.clip(word))
    val side = track.dp(2f)
    Box(
        Modifier
            .beside(track, side, up = -0.15f) { track.across(track.driving.ride.meets[nth]) }
            .testTag("$KIDS_MET_TAG$nth")
            .semantics { contentDescription = spoken }
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
                touched = true
                on.travels.say(word, after = Noise.PUFF)
            }
            .drawBehind {
                val seconds = on.look.clock.floatValue
                BIRDS.forEachIndexed { bird, (x, y, large) ->
                    val leaves = ((flown - bird * 0.07f) / 0.7f).coerceIn(0f, 1f)
                    val pecks = if (leaves > 0f) 0f else maxOf(0f, sin(seconds * 3f + bird * 1.7f)) * 0.05f
                    val foot = Offset(
                        (x + (x - 0.5f) * leaves * 2.2f + 0.05f * sin(leaves * 14f)) * size.width,
                        (y + pecks) * size.height - leaves * leaves * track.board.high,
                    )
                    if (leaves < 1f) picture?.let { picture(it, foot, size.width * large) }
                }
            },
    )
}

private val BIRDS = listOf(
    Triple(0.14f, 0.9f, 0.24f),
    Triple(0.36f, 0.98f, 0.28f),
    Triple(0.6f, 0.88f, 0.22f),
    Triple(0.84f, 0.96f, 0.26f),
)
internal const val KIDS_MET_TAG = "kids-met-"
internal const val PLATFORM = 0.5f
private const val DROPS = 9
private const val WAKES_MS = 900
private const val LEAPS_MS = 1_200
private const val SPLASHES_MS = 800
private const val FLIES_UP_MS = 1_900
