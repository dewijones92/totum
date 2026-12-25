package com.dewijones92.totum.ui.common

import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity

@Composable
fun MessageBar(host: SnackbarHostState, modifier: Modifier = Modifier) {
    val largeText = LocalDensity.current.fontScale >= BUTTON_BELOW_FROM
    SnackbarHost(host, modifier) { Snackbar(it, actionOnNewLine = largeText) }
}

private const val BUTTON_BELOW_FROM = 1.5f
