package com.dewijones92.totum.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/** How far apart two colours are to the eye, from 1 to 21. Text needs 4.5, a shape 3. */
internal fun contrast(one: Color, other: Color): Float {
    val lighter = maxOf(one.luminance(), other.luminance())
    val darker = minOf(one.luminance(), other.luminance())
    return (lighter + 0.05f) / (darker + 0.05f)
}
