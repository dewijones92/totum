@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

@Composable
internal fun MangoStandsBy(look: Look, modifier: Modifier = Modifier) {
    val mascot = LocalMango.current ?: return
    if (LocalMangoIsElsewhere.current) return
    MangoHere(mascot, look.clock, modifier.height(look.room.teller * WITH_ROOM_TO_JUMP)) {}
}

@Composable
internal fun MangoPeeksIn(look: Look) {
    val mascot = LocalMango.current ?: return
    if (LocalAWayOutMayCome.current) return
    val way = remember { Animatable(0f) }
    val there by remember { derivedStateOf { way.value > 0f } }
    LaunchedEffect(mascot.felt) {
        if (mascot.cheers || mascot.curious) {
            way.animateTo(1f, tween(COMES_MS))
            delay(STAYS_MS)
        }
        way.animateTo(0f, tween(COMES_MS))
    }
    if (!there) return
    val peeks = Modifier.requiredSize(PEEKS).graphicsLayer {
        translationX = (way.value - 1f) * size.width * 1.2f
        rotationZ = 9f * way.value
    }
    MangoHere(mascot, look.clock, peeks)
}

private val PEEKS = 88.dp
private const val COMES_MS = 260
private const val STAYS_MS = 1_000L
