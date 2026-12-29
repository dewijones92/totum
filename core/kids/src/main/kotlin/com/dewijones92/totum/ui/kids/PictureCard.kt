@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import com.dewijones92.totum.kids.Clip
import com.dewijones92.totum.kids.Language
import com.dewijones92.totum.theme.KidsCardBack
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsRight
import com.dewijones92.totum.theme.KidsShade
import com.dewijones92.totum.theme.KidsSun
import com.dewijones92.totum.theme.KidsTryAgain
import com.dewijones92.totum.theme.KidsWagons
import com.dewijones92.totum.theme.KidsWindows
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

@Composable
internal fun PictureCard(
    spot: Int,
    size: DpSize,
    drawn: String,
    spoken: String,
    clock: FloatState,
    onTap: () -> Unit,
    language: Language,
    word: Clip?,
    modifier: Modifier = Modifier,
    window: List<Color> = KidsWindows[spot % KidsWindows.size],
    number: Int? = null,
    faceDown: Boolean = false,
    asked: Clip? = null,
    mark: CardMark = CardMark.NONE,
    wobbleToken: Int = 0,
) {
    val lively = rememberLively()
    val wobble = rememberWobble(wobbleToken)
    val side = size.height
    val hint = LocalHint.current.takeIf { it.spot == spot && mark != CardMark.RIGHT }
    val plan = CardPlan(LocalWritten.current.high(language))
    Box(
        modifier
            .size(size)
            .testTag("$KIDS_CARD_TAG$spot")
            .semantics { contentDescription = spoken }
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
                lively.touch()
                onTap()
            }
            .graphicsLayer {
                if (wobble < 1f) {
                    translationX = sin(wobble * 4f * PI.toFloat()) * (1f - wobble) * size.width.toPx() * 0.08f
                }
                alpha = when (mark) {
                    CardMark.DIMMED -> 0.56f
                    CardMark.TRY_AGAIN -> 0.78f
                    else -> 1f
                }
            }
            .sparkling(lively),
    ) {
        if (hint != null) HintHalo(spot, side, clock)
        CardFace(spot, side, drawn, clock, lively, window, faceDown, plan = plan, mark = mark)
        CardIndicator(spot, mark, side)
        number?.let { Number(it, side) }
        if (plan.tag > 0f) WordOnACard(word, DpSize(size.width * 0.9f, side * plan.tag), lights = word != asked)
        if (hint?.hand == true) TouchHere(side * 0.42f, clock)
    }
}

@Composable
private fun BoxScope.TouchHere(side: Dp, clock: FloatState) = Drawn(
    "✋",
    side,
    Modifier.align(Alignment.BottomEnd).testTag(KIDS_HAND_TAG).graphicsLayer {
        val press = abs(sin(clock.floatValue * 3f))
        translationY = press * size.height * 0.16f
        scaleX = 1.08f - press * 0.16f
        scaleY = scaleX
    },
)

@Composable
internal fun CardFace(
    spot: Int,
    side: Dp,
    drawn: String,
    clock: FloatState,
    lively: Lively,
    window: List<Color>,
    faceDown: Boolean,
    modifier: Modifier = Modifier,
    plan: CardPlan = CardPlan(tag = 0f),
    mark: CardMark = CardMark.NONE,
) {
    val turned by animateFloatAsState(if (faceDown) 180f else 0f, tween(TURNS_MS), label = "the card turns")
    val shape = RoundedCornerShape(side * 0.24f)
    val back = turned > 90f
    val borderColour = when (mark) {
        CardMark.RIGHT -> KidsRight
        CardMark.TRY_AGAIN -> KidsTryAgain
        CardMark.DIMMED -> KidsTryAgain.copy(alpha = 0.65f)
        CardMark.NONE -> KidsLight.copy(alpha = 0.8f)
    }
    val borderWidth = if (mark == CardMark.NONE) side * 0.022f else side * 0.036f
    Box(
        modifier
            .fillMaxSize()
            .graphicsLayer {
                val press = 1f + (1f - lively.at) * lively.at * 0.24f
                scaleX = press
                scaleY = press
                rotationY = turned
                cameraDistance = 14f * density
            }
            .shadow(side * 0.05f, shape, ambientColor = KidsShade, spotColor = KidsShade)
            .clip(shape)
            .background(Brush.verticalGradient(if (back) KidsCardBack else window))
            .drawBehind { if (back) starry(lively.star) else stage(plan) }
            .border(borderWidth, borderColour, shape),
    ) {
        if (!back) {
            val manner = remember(drawn) { mannerOf(drawn) }
            Box(
                Modifier.align(Alignment.BottomCenter).padding(bottom = side * (1f - plan.floor))
                    .testTag("$KIDS_PICTURE_TAG$spot"),
            ) {
                Drawn(
                    drawn,
                    side * plan.picture,
                    Modifier.posed { poseOf(manner, lively.at, clock.floatValue, spot) },
                )
            }
        }
        Gloss(shape)
    }
}

@Composable
private fun BoxScope.Gloss(shape: RoundedCornerShape) = Box(
    Modifier.matchParentSize().clip(shape).drawBehind {
        drawOval(
            KidsLight,
            topLeft = Offset(size.width * 0.1f, size.height * 0.055f),
            size = Size(size.width * 0.34f, size.height * 0.07f),
            alpha = 0.45f,
        )
    },
)

@Composable
private fun BoxScope.Number(number: Int, side: Dp) = Box(
    contentAlignment = Alignment.Center,
    modifier = Modifier
        .align(Alignment.TopEnd)
        .offset(x = side * 0.04f, y = -side * 0.04f)
        .size(side * 0.36f)
        .shadow(side * 0.03f, CircleShape)
        .background(KidsLight, CircleShape),
) { Letters("$number", side * 0.23f, colour = KidsWagons[number % KidsWagons.size].last()) }

@Composable
private fun BoxScope.WordOnACard(word: Clip?, size: DpSize, lights: Boolean) {
    val here by animateFloatAsState(if (word == null) 0f else 1f, tween(TURNS_MS), label = "the word comes")
    if (word == null) return
    val placed = Modifier.align(Alignment.BottomCenter).size(size).graphicsLayer { alpha = here }
    NameTag(word, placed, lights = lights)
}

private fun DrawScope.stage(plan: CardPlan) {
    val side = size.height
    val middle = side * (plan.floor - plan.picture / 2)
    drawCircle(KidsLight, side * (plan.picture * 0.6f), Offset(center.x, middle), alpha = 0.35f)
    drawOval(
        KidsLight,
        topLeft = Offset(-size.width * 0.25f, side * (plan.floor - 0.1f)),
        size = Size(size.width * 1.5f, side * 0.7f),
        alpha = 0.5f,
    )
    drawOval(
        KidsShade,
        topLeft = Offset(center.x - side * 0.25f, side * (plan.floor - 0.05f)),
        size = Size(side * 0.5f, side * 0.09f),
        alpha = 0.18f,
    )
}

private fun DrawScope.starry(star: Path) {
    repeat(16) { nth ->
        val row = nth / 4
        val at = Offset((nth % 4 + 0.25f + row % 2 * 0.5f) / 4f * size.width, (row + 0.5f) / 4f * size.height)
        placed(star, at, size.minDimension * 0.055f, KidsLight, alpha = 0.3f)
    }
    placed(star, center, size.minDimension * 0.25f, KidsSun)
}

internal const val KIDS_CARD_TAG = "kids-card-"
internal const val KIDS_PICTURE_TAG = "kids-picture-"
private const val TURNS_MS = 420
