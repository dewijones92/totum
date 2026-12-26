@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.kids.Language
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsSun
import com.dewijones92.totum.theme.KidsTrunk
import com.dewijones92.totum.theme.KidsWagons
import com.dewijones92.totum.theme.KidsWindows
import kotlin.math.sin

@Composable
internal fun FlagRope(visit: Visit, look: Look, across: Int, modifier: Modifier = Modifier) {
    val high = if (look.room.large) 62.dp else 42.dp
    Column(modifier, Arrangement.spacedBy(4.dp)) {
        (visit.languages + null).chunked(across).forEachIndexed { row, flags ->
            Row(
                modifier.drawBehind { rope() },
                Arrangement.spacedBy(if (look.room.large) 20.dp else 4.dp, Alignment.CenterHorizontally),
            ) {
                flags.forEachIndexed { nth, language ->
                    Hanging(language, visit, look, high, seed = row * across + nth)
                }
            }
        }
    }
}

@Composable
private fun Hanging(language: Language?, visit: Visit, look: Look, high: Dp, seed: Int) {
    val chosen = language == visit.chosen
    val name = language?.ownName ?: stringResource(R.string.kids_every_language)
    val large by animateFloatAsState(
        if (chosen) 1f else 0f,
        spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow),
        label = "the flag that is chosen",
    )
    Box(
        contentAlignment = Alignment.TopCenter,
        modifier = Modifier
            .size(if (look.room.low) 64.dp else maxOf(high * FLAG_SHAPE * 1.26f, 64.dp), maxOf(high * 1.5f, 64.dp))
            .testTag("$KIDS_FLAG_TAG${language?.code ?: EVERY}")
            .semantics { contentDescription = name }
            .selectable(
                selected = chosen,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.RadioButton,
                onClick = { visit.choose(language) },
            )
            .graphicsLayer {
                transformOrigin = TransformOrigin(0.5f, 0f)
                rotationZ = sin(look.clock.floatValue * 1.3f + seed * 1.7f) * 3f
                scaleX = 0.94f + large * 0.22f
                scaleY = scaleX
            },
    ) {
        Box(Modifier.padding(top = high * 0.14f).drawBehind { ring(large.coerceIn(0f, 1f)) }) {
            if (language == null) Rainbow(high) else Flag(language, high)
        }
        Spacer(Modifier.size(high * 0.2f).drawBehind { drawCircle(KidsSun) })
    }
}

@Composable
private fun Rainbow(high: Dp) = Spacer(
    Modifier
        .size(high * FLAG_SHAPE, high)
        .clip(RoundedCornerShape(high * 0.14f))
        .drawBehind {
            drawRect(KidsWindows[1].first())
            val band = size.height * 0.15f
            KidsWagons.forEachIndexed { nth, colours ->
                val radius = size.height * 0.82f - nth * band
                drawCircle(colours.last(), radius, Offset(center.x, size.height), style = Stroke(band))
            }
        },
)

private fun DrawScope.ring(share: Float) {
    val wide = size.height * 0.1f * share
    drawRoundRect(
        color = if (share > 0f) KidsSun else KidsLight,
        topLeft = Offset(-wide, -wide),
        size = Size(size.width + wide * 2, size.height + wide * 2),
        cornerRadius = CornerRadius(size.height * 0.2f),
    )
}

private fun DrawScope.rope() {
    val line = Path().apply {
        moveTo(0f, 0f)
        quadraticTo(center.x, size.height * 0.2f, size.width, 0f)
    }
    drawPath(line, KidsTrunk, style = Stroke(3.dp.toPx()))
}

internal const val KIDS_FLAG_TAG = "kids-flag-"
internal const val EVERY = "all"
