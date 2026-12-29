@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

internal class CardPlan(val tag: Float) {
    private val under = if (tag > 0f) tag else 0.13f
    val floor = 1f - under
    val picture = if (tag > 0f) floor - 0.07f else 0.68f

    fun tagEnds(grown: Float): Float = 1f - tag + tag * grown
}
