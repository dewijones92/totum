@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.kids.Clip
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.kids.KidsVoice
import com.dewijones92.totum.theme.KidsBlanket
import com.dewijones92.totum.theme.KidsLamp
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsStone
import kotlinx.coroutines.delay
import kotlin.math.sin

@Composable
internal fun isEvening(atRest: Boolean, endsInMs: () -> Long?): Boolean {
    var evening by remember { mutableStateOf(false) }
    LaunchedEffect(atRest) {
        if (!atRest || evening) return@LaunchedEffect
        delay(maxOf(endsInMs() ?: return@LaunchedEffect, ARRIVES_FIRST_MS))
        Diag.log(KidsCorner.TAG, "the visit is over; evening comes")
        evening = true
    }
    return evening
}

/** The end of a visit: everybody sleeps, a touch says good night, and nothing asks anybody to go on (ADR 306). */
@Composable
internal fun Evening(goodNight: Clip?, abed: List<String>, air: Air, look: Look, voice: KidsVoice) {
    val spoken = stringResource(R.string.kids_good_night)
    val night = air.copy(night = true, firstToPass = null)
    val room = look.room
    Box(
        Modifier
            .fillMaxSize()
            .testTag(KIDS_EVENING_TAG)
            .semantics { contentDescription = spoken }
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
                goodNight?.let { voice.say(listOf(it)) }
            },
    ) {
        NightFalls(air.copy(firstToPass = null), night, look.clock)
        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            InBed(abed, room, landOf(Place.MEADOW, night).copy(smoke = Color.Transparent), look.clock)
            val high = LocalWritten.current.let { written -> goodNight?.let { written.high(it.language) } ?: 0f }
            if (goodNight != null && high > 0f) {
                val wide = with(LocalDensity.current) { minOf(room.stage.wide * 0.7f, room.stage.high * 0.8f).toDp() }
                val top = with(LocalDensity.current) { (room.stage.high * 0.2f).toDp() }
                NameTag(goodNight, Modifier.align(Alignment.TopCenter).padding(top = top).size(wide, wide * high))
            }
        }
    }
}

@Composable
private fun NightFalls(day: Air, night: Air, clock: FloatState) {
    var fallen by remember { mutableStateOf(day.night) }
    LaunchedEffect(Unit) { fallen = true }
    Crossfade(fallen, animationSpec = tween(NIGHT_FALLS_MS), label = "the night falls") { dark ->
        Scenery(Place.MEADOW, if (dark) night else day, clock)
    }
}

@Composable
private fun BoxScope.InBed(abed: List<String>, room: Room, land: Land, clock: FloatState) {
    val shot = room.stage.abed(abed.size)
    val mascot = LocalMango.current
    val train = with(LocalDensity.current) { (shot.unit * TALL).toDp() }
    val mango = with(LocalDensity.current) { (room.stage.high * if (room.wide) 0.42f else 0.2f).toDp() }
    Spacer(Modifier.fillMaxSize().graphicsLayer().drawBehind { shed(shot) })
    Train(
        wagons = abed.size,
        aboard = abed,
        land = land,
        clock = clock,
        modifier = Modifier.align(Alignment.BottomStart),
        rolling = Rolling(shot),
    )
    Spacer(
        Modifier.fillMaxSize().graphicsLayer().drawBehind {
            abed.indices.forEach { nth -> blanket(shot, nth, clock.floatValue) }
        },
    )
    if (mascot == null) return
    val lies = if (room.wide) {
        Modifier.align(Alignment.BottomEnd).padding(end = EDGE, bottom = train * 0.3f)
    } else {
        Modifier.align(Alignment.BottomCenter).padding(bottom = train + 8.dp)
    }
    MangoHere(mascot, clock, lies.height(mango))
}

internal fun Stage.abed(wagons: Int): Shot {
    val sideways = wide > high
    val length = wagons + ENGINE_LENGTH
    val share = if (sideways) SIDEWAYS_SHARE else UPRIGHT_SHARE
    val unit = minOf(wide * share / length, high * (if (sideways) 0.36f else 0.2f) / TALL)
    val start = if (sideways) wide * 0.05f else (wide - unit * length) / 2
    return Shot(unit, start, unit * RAIL)
}

private fun DrawScope.shed(shot: Shot) {
    val foot = Offset(shot.start + shot.unit * 0.66f, size.height - shot.lift)
    val tall = shot.unit * 1.62f
    arch(foot, tall * 1.14f, Brush.verticalGradient(KidsStone, startY = foot.y - tall * 1.14f, endY = foot.y))
    arch(foot, tall, Brush.radialGradient(KidsLamp, center = foot - Offset(0f, tall * 0.6f), radius = tall * 0.8f))
}

private fun DrawScope.blanket(shot: Shot, nth: Int, seconds: Float) {
    val unit = shot.unit
    val left = shot.start + unit * (ENGINE_LENGTH + nth)
    val rail = size.height - shot.lift
    val breath = sin(seconds * 1.1f + nth) * unit * 0.012f
    val top = rail - unit * 0.6f + breath
    val low = rail - unit * 0.36f
    val cloth = Path().apply {
        moveTo(left - unit * 0.02f, low)
        lineTo(left - unit * 0.02f, top + unit * 0.05f)
        cubicTo(left + unit * 0.2f, top + unit * 0.12f, left + unit * 0.26f, top - breath * 2, left + unit * 0.44f, top)
        cubicTo(left + unit * 0.62f, top - breath * 2, left + unit * 0.7f, top + unit * 0.12f, left + unit * 0.9f, top)
        lineTo(left + unit * 0.9f, low)
        quadraticTo(left + unit * 0.44f, low + unit * 0.08f, left - unit * 0.02f, low)
        close()
    }
    drawPath(cloth, Brush.verticalGradient(KidsBlanket, startY = top, endY = low))
    val hem = Path().apply {
        moveTo(left + unit * 0.05f, low - unit * 0.07f)
        quadraticTo(left + unit * 0.44f, low, left + unit * 0.83f, low - unit * 0.07f)
    }
    drawPath(hem, KidsLight, alpha = 0.6f, style = Stroke(unit * 0.03f, cap = StrokeCap.Round))
}

internal const val KIDS_EVENING_TAG = "kids-evening"
internal const val ARRIVES_FIRST_MS = 700L
internal const val NIGHT_FALLS_MS = 2_500
private const val SIDEWAYS_SHARE = 0.6f
private const val UPRIGHT_SHARE = 0.86f
