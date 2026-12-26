@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.kids.Language
import kotlin.math.PI
import kotlin.math.sin

@get:DrawableRes
internal val Language.flag: Int
    get() = when (this) {
        Language.MANDARIN -> R.drawable.kids_flag_tw
        Language.WELSH -> R.drawable.kids_flag_gb_wls
        Language.ENGLISH -> R.drawable.kids_flag_gb
    }

@Composable
internal fun Flag(language: Language, high: Dp, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(high * 0.14f)
    Image(
        painter = painterResource(language.flag),
        contentDescription = null,
        modifier = modifier
            .size(high * FLAG_SHAPE, high)
            .clip(shape)
            .border(1.dp, MaterialTheme.colorScheme.outline, shape),
    )
}

@Composable
internal fun WavingFlag(language: Language, high: Dp) {
    val waved = remember { Animatable(1f) }
    LaunchedEffect(language) {
        waved.snapTo(0f)
        waved.animateTo(1f, tween(WAVES_MS, easing = LinearEasing))
    }
    Flag(
        language,
        high,
        Modifier.graphicsLayer {
            rotationZ = sin(waved.value * 3f * PI.toFloat()) * (1f - waved.value) * 8f
            transformOrigin = TransformOrigin(0f, 1f)
        },
    )
}

internal const val FLAG_SHAPE = 4f / 3f
private const val WAVES_MS = 1_400
