@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.kids.KidsVoice
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsWagons
import kotlin.math.abs
import kotlin.math.sin

@Composable
internal fun Teller(voice: KidsVoice, clock: FloatState, side: Dp, onAgain: () -> Unit, modifier: Modifier = Modifier) {
    val speaking by voice.speaking.collectAsStateWithLifecycle()
    val lively = rememberLively()
    LaunchedEffect(speaking) { if (speaking) lively.touch() }
    val again = stringResource(R.string.kids_say_again)
    Row(
        verticalAlignment = Alignment.Top,
        modifier = modifier
            .testTag(KIDS_AGAIN_TAG)
            .semantics { contentDescription = again }
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
                lively.touch()
                onAgain()
            },
    ) {
        Drawn("🐉", side, Modifier.posed { poseOf(Manner.SWAY, lively.at, clock.floatValue, seed = 3) })
        Spacer(
            Modifier.size(side * 0.86f, side * 0.62f)
                .drawBehind { bubble(if (speaking) clock.floatValue else null) },
        )
    }
}

private fun DrawScope.bubble(speakingAt: Float?) {
    val tail = Path().apply {
        moveTo(size.width * 0.2f, size.height * 0.62f)
        lineTo(-size.width * 0.02f, size.height)
        lineTo(size.width * 0.42f, size.height * 0.84f)
        close()
    }
    drawPath(tail, KidsLight)
    drawOval(KidsLight, topLeft = Offset(size.width * 0.06f, 0f), size = Size(size.width * 0.94f, size.height * 0.9f))
    KidsWagons.forEachIndexed { nth, colours ->
        val loud = speakingAt?.let { 0.16f + 0.4f * abs(sin(it * 9f + nth * 1.4f)) } ?: (0.18f + 0.1f * (nth % 2))
        val bar = Size(size.width * 0.09f, size.height * loud)
        drawRoundRect(
            color = colours.last(),
            topLeft = Offset(size.width * (0.27f + nth * 0.14f), size.height * 0.45f - bar.height / 2),
            size = bar,
            cornerRadius = CornerRadius(bar.width / 2),
        )
    }
}

internal const val KIDS_AGAIN_TAG = "kids-again"
