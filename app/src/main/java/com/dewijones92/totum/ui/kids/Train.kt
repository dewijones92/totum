@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.kids.Reward
import com.dewijones92.totum.theme.KidsGold
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsPennants
import com.dewijones92.totum.theme.KidsRainbow
import com.dewijones92.totum.theme.KidsSpoke
import com.dewijones92.totum.theme.KidsSteel
import com.dewijones92.totum.theme.KidsSun
import com.dewijones92.totum.theme.KidsWagons
import com.dewijones92.totum.theme.KidsWheel
import kotlin.math.sin

@Composable
internal fun Train(
    wagons: Int,
    aboard: List<String?>,
    land: Land,
    clock: FloatState,
    modifier: Modifier = Modifier,
    tallest: Dp = TALLEST,
    rolling: Rolling? = null,
) {
    val engine = rememberPicture("🚂")
    val crew = rememberCrew()
    val rewards = LocalRewards.current
    val star = remember { starPath() }
    val loads = List(wagons) { wagon -> rememberLoad(aboard.getOrNull(wagon)) }
    BoxWithConstraints(modifier.fillMaxWidth().testTag(KIDS_TRAIN_TAG), contentAlignment = Alignment.BottomStart) {
        val density = LocalDensity.current
        val rolls = rolling
            ?: with(density) { Rolling(Stage(maxWidth.toPx(), 0f, tallest.toPx()).whole(wagons)) }
        Spacer(
            Modifier
                .fillMaxWidth()
                .height(with(density) { (rolls.rest.unit * TALL).toDp() })
                .graphicsLayer {
                    translationX = rolls.by() * size.width % (rolls.shot().unit * SLEEPERS_APART)
                }
                .drawBehind { rails(rolls.shot(), land.track) },
        )
        Spacer(
            Modifier.matchParentSize().graphicsLayer().drawBehind {
                smoke(rolls.shot(), land.smoke, clock.floatValue, rewards, star)
            },
        )
        Spacer(
            Modifier.matchParentSize().graphicsLayer().drawBehind {
                val shot = rolls.shot()
                val unit = shot.unit
                val rail = size.height - shot.lift
                loads.forEachIndexed { nth, load ->
                    val at = Offset(shot.start + unit * (ENGINE_LENGTH + nth), rail)
                    if (at.x > size.width + unit) return@forEachIndexed
                    val foot = at + Offset(unit * 0.44f, -unit * (0.22f + rolls.sitsUp + (1f - load.settled.value)))
                    load.picture?.takeUnless { rolls.gone(nth) }?.let { picture(it, foot, unit * 0.72f) }
                    wagon(at, unit, KidsWagons[nth % KidsWagons.size], rewards)
                }
            },
        )
        Spacer(
            Modifier.matchParentSize().graphicsLayer().drawBehind {
                val shot = rolls.shot()
                val unit = shot.unit
                val rail = size.height - shot.lift
                val golden = Reward.GOLDEN_WHEEL in rewards
                for (nth in loads.indices) {
                    val at = Offset(shot.start + unit * (ENGINE_LENGTH + nth), rail)
                    if (at.x < size.width + unit) spokes(at, unit, rolls.by() * size.width, golden)
                }
                val hum = sin(clock.floatValue * 5f) * unit * 0.01f
                val foot = Offset(shot.start + unit * 0.66f, rail + unit * 0.08f + hum)
                engine?.let { picture(it, foot, unit * 1.3f) }
                if (golden) {
                    placed(star, foot + Offset(-unit * 0.44f, -unit * 0.54f), unit * 0.14f, KidsGold)
                }
                drawCrew(crew, foot, unit * 1.3f, golden = rewards.isNotEmpty())
            },
        )
    }
}

internal fun tallestTrain(high: Dp): Dp = minOf(TALLEST, high * TRAIN_SHARE)

private class Load(val picture: ImageBitmap?, val settled: State<Float>)

@Composable
private fun rememberLoad(drawn: String?): Load {
    val picture = drawn?.let { rememberPicture(it) }
    val settled = animateFloatAsState(
        targetValue = if (drawn == null) 0f else 1f,
        animationSpec = spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessLow),
        label = "hops aboard",
    )
    return remember(picture, settled) { Load(picture, settled) }
}

private fun DrawScope.rails(shot: Shot, track: Color) {
    val unit = shot.unit
    val top = size.height - shot.lift
    drawRect(track, Offset(-size.width, top), Size(size.width * 3, unit * 0.05f))
    val apart = unit * SLEEPERS_APART
    var x = -apart - size.width * 0.12f
    while (x < size.width * 1.12f) {
        drawRect(track, Offset(x, top + unit * 0.05f), Size(unit * 0.12f, unit * 0.08f))
        x += apart
    }
}

private fun DrawScope.smoke(
    shot: Shot,
    colour: Color,
    seconds: Float,
    rewards: Set<Reward>,
    star: Path,
) {
    val rail = size.height - shot.lift
    val rainbow = Reward.RAINBOW_STEAM in rewards
    val stars = Reward.STAR_TRAIL in rewards
    repeat(PUFFS) { nth ->
        val risen = (seconds * 0.45f + nth / PUFFS.toFloat()) % 1f
        val at = Offset(shot.start + shot.unit * (0.42f + risen * 0.7f), rail - shot.unit * (1.08f + risen * 0.5f))
        val puff = if (rainbow) KidsRainbow[nth % KidsRainbow.size] else colour
        drawCircle(puff, shot.unit * (0.08f + risen * 0.17f), at, alpha = (1f - risen) * 0.8f)
        if (stars) {
            val sparkle = at + Offset(shot.unit * 0.14f, -shot.unit * 0.08f)
            placed(star, sparkle, shot.unit * (0.08f + 0.04f * (nth % 2)), KidsSun, alpha = (1f - risen) * 0.95f)
        }
    }
}

private fun DrawScope.wagon(at: Offset, unit: Float, colours: List<Color>, rewards: Set<Reward>) {
    drawRect(KidsWheel, at + Offset(-unit * 0.12f, -unit * 0.24f), Size(unit * 0.16f, unit * 0.05f))
    val top = at.y - unit * 0.48f
    drawRoundRect(
        brush = Brush.verticalGradient(colours, startY = top, endY = top + unit * 0.36f),
        topLeft = Offset(at.x, top),
        size = Size(unit * 0.88f, unit * 0.36f),
        cornerRadius = CornerRadius(unit * 0.1f),
    )
    drawRoundRect(
        color = KidsLight,
        topLeft = Offset(at.x + unit * 0.06f, top + unit * 0.04f),
        size = Size(unit * 0.76f, unit * 0.055f),
        cornerRadius = CornerRadius(unit * 0.03f),
        alpha = 0.45f,
    )
    if (Reward.FESTIVE_BUNTING in rewards) bunting(at.x, top + unit * 0.06f, unit)
    val golden = Reward.GOLDEN_WHEEL in rewards
    WHEELS.forEach { x -> wheel(at + Offset(unit * x, -unit * 0.1f), unit * WHEEL, golden) }
}

private fun DrawScope.spokes(at: Offset, unit: Float, rolled: Float, golden: Boolean) = WHEELS.forEach { x ->
    val middle = at + Offset(unit * x, -unit * 0.1f)
    val radius = unit * WHEEL
    val reach = Offset(radius * 0.6f, 0f)
    val turned = -Math.toDegrees((rolled / radius).toDouble()).toFloat()
    repeat(3) { spoke ->
        rotate(spoke * 60f + turned, middle) {
            drawLine(KidsSpoke, middle - reach, middle + reach, strokeWidth = radius * 0.14f)
        }
    }
    drawCircle(if (golden) KidsGold else KidsSpoke, radius * 0.24f, middle)
}

private fun DrawScope.bunting(left: Float, top: Float, unit: Float) = repeat(BUNTING_FLAGS) { nth ->
    val flagWide = unit * 0.16f
    val x = left + unit * 0.12f + nth * flagWide
    val flag = Path().apply {
        moveTo(x, top)
        lineTo(x + flagWide, top)
        lineTo(x + flagWide / 2f, top + unit * 0.14f)
        close()
    }
    drawPath(flag, KidsPennants[nth % KidsPennants.size])
}

private fun DrawScope.wheel(middle: Offset, radius: Float, golden: Boolean) {
    drawCircle(KidsWheel, radius, middle)
    val rim = if (golden) listOf(KidsSun, KidsGold) else KidsSteel
    val shine = Brush.verticalGradient(rim, startY = middle.y - radius, endY = middle.y + radius)
    drawCircle(shine, radius * 0.68f, middle)
}

internal const val KIDS_TRAIN_TAG = "kids-train"
internal val TALLEST = 150.dp
private const val TRAIN_SHARE = 0.2f
private const val PUFFS = 5
private const val SLEEPERS_APART = 0.24f
private const val WHEEL = 0.115f
private val WHEELS = listOf(0.22f, 0.66f)
private const val BUNTING_FLAGS = 4
