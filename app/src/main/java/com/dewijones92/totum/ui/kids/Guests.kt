@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsWheel

@Composable
internal fun Greeting(
    drawn: String,
    side: Dp,
    spoken: String,
    tag: String,
    clock: FloatState,
    onTouch: () -> Unit,
    modifier: Modifier = Modifier,
    seed: Int = 0,
    dances: Boolean = false,
    jumper: Color? = null,
    content: @Composable () -> Unit = { Drawn(drawn, side) },
) {
    val lively = rememberLively()
    val manner = if (jumper != null || dances) Manner.HOP else mannerOf(drawn)
    Box(
        contentAlignment = Alignment.TopCenter,
        modifier = modifier
            .swelling(tag)
            .testTag(tag)
            .semantics { contentDescription = spoken }
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
                lively.touch()
                onTouch()
            }
            .sparkling(lively)
            .posed {
                val seconds = clock.floatValue
                val moved = if (dances && lively.at >= 1f) (seconds * 0.5f + seed * 0.21f) % 1f * 0.999f else lively.at
                poseOf(manner, moved, seconds, seed)
            },
    ) {
        if (jumper != null) Spacer(Modifier.size(side, side * TALL_GUEST).drawBehind { guestJumper(jumper) })
        content()
    }
}

internal fun DrawScope.guestJumper(jumper: Color) {
    val wide = size.width
    listOf(0.36f, 0.64f).forEach { x ->
        drawOval(KidsWheel, Offset(wide * (x - 0.13f), size.height - wide * 0.14f), Size(wide * 0.26f, wide * 0.14f))
    }
    val top = wide * 0.78f
    val body = Size(wide * 0.76f, size.height - top - wide * 0.07f)
    drawRoundRect(jumper, Offset(wide * 0.12f, top), body, CornerRadius(wide * 0.3f))
    val hem = Offset(wide * 0.2f, top + body.height * 0.62f)
    drawRoundRect(KidsLight, hem, Size(wide * 0.6f, wide * 0.07f), CornerRadius(wide * 0.035f), alpha = 0.6f)
}

internal const val TALL_GUEST = 1.55f
