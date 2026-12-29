@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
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
import com.dewijones92.totum.kids.Chapter
import com.dewijones92.totum.kids.Voyage
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsSun
import com.dewijones92.totum.theme.KidsToy
import kotlin.math.sin

internal fun Chapter.before(): Chapter? = Chapter.entries.getOrNull(ordinal - 1)

internal fun Chapter.afterIn(voyage: Voyage): Chapter? =
    Chapter.entries.getOrNull(ordinal + 1)?.takeIf(voyage::reached)

@Composable
internal fun WorldSign(
    to: Chapter,
    forward: Boolean,
    side: Dp,
    modifier: Modifier = Modifier,
    calls: Boolean = false,
    onTouch: () -> Unit,
) {
    val spoken = stringResource(R.string.kids_to_chapter, stringResource(to.look.title))
    val clock = LocalClock.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(side)
            .testTag("$KIDS_WORLD_TAG${to.name.lowercase()}")
            .semantics { contentDescription = spoken }
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) { onTouch() }
            .graphicsLayer {
                val breath = if (calls) sin(clock.floatValue * 2.4f) * 0.05f else 0f
                scaleX = 1f + breath
                scaleY = scaleX
            }
            .drawBehind { if (calls) drawCircle(KidsSun, size.width * 0.6f, alpha = 0.75f) }
            .shadow(4.dp, CircleShape)
            .background(KidsLight, CircleShape)
            .drawWithContent {
                drawContent()
                chevron(forward)
            },
    ) { Drawn(to.look.drawn, side * 0.6f) }
}

private fun DrawScope.chevron(forward: Boolean) {
    val toward = if (forward) 1f else -1f
    val tip = center.x + toward * size.width * 0.46f
    val arrow = Path().apply {
        moveTo(tip - toward * size.width * 0.11f, size.height * 0.36f)
        lineTo(tip, center.y)
        lineTo(tip - toward * size.width * 0.11f, size.height * 0.64f)
    }
    listOf(KidsLight to 0.15f, KidsToy to 0.075f).forEach { (colour, thick) ->
        drawPath(arrow, colour, style = Stroke(size.width * thick, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

internal const val KIDS_WORLD_TAG = "kids-world-"
