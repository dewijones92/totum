package com.dewijones92.totum.tv

import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

@Composable
internal fun TvButton(words: String, first: Boolean = false, onClick: () -> Unit) {
    val here = remember { FocusRequester() }
    var chosen by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Button(
        onClick = onClick,
        modifier = Modifier
            .focusRequester(here)
            .onFocusChanged { chosen = it.isFocused }
            .scale(if (chosen) CHOSEN_SCALE else 1f),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (chosen) colors.primary else Color.Transparent,
            contentColor = if (chosen) colors.onPrimary else colors.onSurfaceVariant,
        ),
        border = if (chosen) BorderStroke(3.dp, colors.onBackground) else BorderStroke(1.dp, colors.outline),
    ) { Text(words) }
    if (first) {
        LaunchedEffect(Unit) {
            withFrameNanos {}
            here.requestFocus()
        }
    }
}

@Composable
internal fun CarefulButton(words: String, again: String?, first: Boolean = false, onSure: () -> Unit) {
    var sure by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(sure) {
        delay(TvTimes.WORDS_STAY_MS)
        sure = false
    }
    TvButton(
        again?.takeIf { sure } ?: words,
        first = first,
        onClick = {
            val goes = sure || again == null
            sure = !goes
            if (goes) onSure()
        },
    )
}

private const val CHOSEN_SCALE = 1.1f
