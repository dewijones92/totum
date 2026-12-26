package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

@Composable
internal fun KidsBanner(modifier: Modifier = Modifier, clock: FloatState = remember { mutableFloatStateOf(STILL_AT) }) {
    val night = MaterialTheme.colorScheme.background.luminance() < DARK
    Box(modifier) {
        Scenery(Place.MEADOW, Air(night), clock, Modifier.fillMaxSize())
        Train(
            wagons = LOADS.size,
            aboard = LOADS,
            track = landOf(Place.MEADOW, Air(night)).track,
            clock = clock,
            modifier = Modifier.align(Alignment.BottomCenter),
            tallest = TALLEST_HERE,
        )
    }
}

internal const val DARK = 0.4f
private const val STILL_AT = 4f
private val LOADS = listOf("🐶", "🦁", "🦆", "🦖", "🐸")
private val TALLEST_HERE = 96.dp
