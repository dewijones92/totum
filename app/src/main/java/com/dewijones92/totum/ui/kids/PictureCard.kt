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
import com.dewijones92.totum.theme.KidsCardBack
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsShade
import com.dewijones92.totum.theme.KidsSun
import com.dewijones92.totum.theme.KidsWagons
import com.dewijones92.totum.theme.KidsWindows

@Composable
internal fun PictureCard(
    spot: Int,
    side: Dp,
    drawn: String,
    spoken: String,
    clock: FloatState,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    window: List<Color> = KidsWindows[spot % KidsWindows.size],
    number: Int? = null,
    faceDown: Boolean = false,
) {
    val lively = rememberLively()
    Box(
        modifier
            .size(side)
            .testTag("$KIDS_CARD_TAG$spot")
            .semantics { contentDescription = spoken }
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
                lively.touch()
                onTap()
            }
            .sparkling(lively),
    ) {
        CardFace(spot, side, drawn, clock, lively, window, faceDown)
        number?.let { Number(it, side) }
    }
}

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
) {
    val turned by animateFloatAsState(if (faceDown) 180f else 0f, tween(TURNS_MS), label = "the card turns")
    val shape = RoundedCornerShape(side * 0.24f)
    val back = turned > 90f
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
            .drawBehind { if (back) starry(lively.star) else stage() }
            .border(side * 0.022f, KidsLight.copy(alpha = 0.8f), shape),
    ) {
        if (!back) {
            val manner = remember(drawn) { mannerOf(drawn) }
            Drawn(
                drawn,
                side * 0.68f,
                Modifier.align(Alignment.BottomCenter).padding(bottom = side * 0.13f)
                    .posed { poseOf(manner, lively.at, clock.floatValue, spot) },
            )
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

private fun DrawScope.stage() {
    drawCircle(KidsLight, size.width * 0.4f, Offset(size.width * 0.5f, size.height * 0.46f), alpha = 0.35f)
    drawOval(
        KidsLight,
        topLeft = Offset(-size.width * 0.25f, size.height * 0.77f),
        size = Size(size.width * 1.5f, size.height * 0.54f),
        alpha = 0.5f,
    )
    drawOval(
        KidsShade,
        topLeft = Offset(size.width * 0.25f, size.height * 0.82f),
        size = Size(size.width * 0.5f, size.height * 0.09f),
        alpha = 0.18f,
    )
}

private fun DrawScope.starry(star: Path) {
    repeat(16) { nth ->
        val row = nth / 4
        val at = Offset((nth % 4 + 0.25f + row % 2 * 0.5f) / 4f * size.width, (row + 0.5f) / 4f * size.height)
        placed(star, at, size.width * 0.055f, KidsLight, alpha = 0.3f)
    }
    placed(star, center, size.width * 0.25f, KidsSun)
}

internal const val KIDS_CARD_TAG = "kids-card-"
private const val TURNS_MS = 420
