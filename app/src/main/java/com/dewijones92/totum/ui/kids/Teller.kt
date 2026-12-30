@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.kids.Clip
import com.dewijones92.totum.kids.KidsVoice
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsTagEdge
import com.dewijones92.totum.theme.KidsWagons
import kotlin.math.abs
import kotlin.math.sin

@Composable
internal fun Teller(asked: Clip, voice: KidsVoice, look: Look, modifier: Modifier = Modifier) {
    val saying by voice.saying.collectAsStateWithLifecycle()
    val speaking = saying != null
    val again = stringResource(R.string.kids_say_again)
    val side = look.room.teller
    val elsewhere = LocalMangoIsElsewhere.current
    val practice = LocalPractice.current
    fun again() {
        voice.say(listOf(asked))
        practice.showAgain()
    }
    val touched = modifier
        .testTag(KIDS_AGAIN_TAG)
        .semantics { contentDescription = again }
        .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
            again()
        }
    val mango = @Composable {
        val high = side * WITH_ROOM_TO_JUMP
        LocalMango.current?.let { mascot ->
            if (elsewhere) {
                ShowMeAgain(SIGN, onTouch = ::again)
            } else {
                Box(Modifier.whereItFits(SMALLEST_MANGO)) {
                    MangoHere(mascot, look.clock, Modifier.height(high), onTouch = ::again)
                    ShowMeAgain(signBeside(high), Modifier.align(Alignment.BottomEnd), ::again)
                }
            }
        }
    }
    val high = LocalWritten.current.high(asked.language)
    when {
        high == 0f -> Row(touched, verticalAlignment = Alignment.Top) {
            mango()
            Spacer(
                Modifier.size(side * 0.86f, side * 0.62f)
                    .drawBehind { bubble(if (speaking) look.clock.floatValue else null) },
            )
        }
        look.room.wide -> Column(touched, Arrangement.spacedBy(side * 0.08f)) {
            Asked(asked, Modifier.size(side * 1.9f, side * 2f * high).tailed(Offset(0.3f, 1.2f), elsewhere))
            mango()
        }
        else -> Row(touched, Arrangement.spacedBy(side * 0.12f), Alignment.CenterVertically) {
            mango()
            Asked(asked, Modifier.size(side * 2f, side * 2f * high).tailed(Offset(-0.06f, 0.9f), elsewhere))
        }
    }
}

@Composable
private fun Asked(word: Clip, modifier: Modifier) = NameTag(word, modifier, grows = 0.08f, middle = false)

private fun Modifier.whereItFits(smallest: Dp): Modifier = layout { measurable, room ->
    val placeable = measurable.measure(room)
    if (room.maxHeight < smallest.roundToPx()) {
        layout(0, 0) {}
    } else {
        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
    }
}

private fun Modifier.tailed(tip: Offset, nobody: Boolean): Modifier {
    if (nobody) return this
    return drawBehind {
        val tail = Path().apply {
            moveTo(size.width * 0.12f, size.height * 0.5f)
            lineTo(size.width * tip.x, size.height * tip.y)
            lineTo(size.width * 0.3f, size.height * 0.7f)
            close()
        }
        drawPath(tail, KidsTagEdge)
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
private val SMALLEST_MANGO = 40.dp
