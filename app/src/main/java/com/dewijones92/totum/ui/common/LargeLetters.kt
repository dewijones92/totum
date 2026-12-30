package com.dewijones92.totum.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity

/** Letters so large that what fits beside or under something at the ordinary size no longer does. */
@Composable
internal fun lettersAreLarge(): Boolean = LocalDensity.current.fontScale >= LARGE_FROM

private const val LARGE_FROM = 1.5f
