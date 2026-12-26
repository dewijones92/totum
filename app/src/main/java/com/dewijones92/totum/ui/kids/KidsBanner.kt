package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.kids.mango.Wardrobe

@Composable
internal fun KidsBanner(
    modifier: Modifier = Modifier,
    clock: FloatState = remember { mutableFloatStateOf(STILL_AT) },
    wardrobe: Wardrobe = Wardrobe(),
    onTouch: (() -> Unit)? = null,
) {
    val mascot = rememberMascot(clock, wardrobe)
    val night = MaterialTheme.colorScheme.background.luminance() < DARK
    Box(modifier) {
        Scenery(Place.MEADOW, Air(night), clock, Modifier.fillMaxSize())
        Train(
            wagons = LOADS.size,
            aboard = LOADS,
            land = landOf(Place.MEADOW, Air(night)),
            clock = clock,
            modifier = Modifier.align(Alignment.BottomCenter),
            tallest = TALLEST_HERE,
        )
        MangoHere(
            mascot = mascot,
            clock = clock,
            modifier = Modifier.align(Alignment.BottomEnd).fillMaxHeight(TALL_HERE),
            tiny = true,
            onTouch = onTouch,
        )
    }
}

@Composable
internal fun rememberWardrobe(corner: KidsCorner): Wardrobe {
    val journey by corner.journey.collectAsStateWithLifecycle()
    LaunchedEffect(corner) { corner.readTheJourney() }
    return journey?.wardrobe ?: Wardrobe()
}

internal const val DARK = 0.4f
private const val STILL_AT = 4f
private const val TALL_HERE = 0.8f
private val LOADS = listOf("🐶", "🦁", "🦆", "🦖", "🐸")
private val TALLEST_HERE = 96.dp
