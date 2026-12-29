package com.dewijones92.totum.ui.kids

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.kids.mango.Wardrobe

@Composable
internal fun rememberWardrobe(corner: KidsCorner): Wardrobe {
    val journey by corner.journey.collectAsStateWithLifecycle()
    LaunchedEffect(corner) { corner.readTheJourney() }
    return journey?.wardrobe ?: Wardrobe()
}
