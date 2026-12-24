package com.dewijones92.totum.dailyalarms

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.theme.LocalLaurel

@Composable
internal fun RingPage(time: String, label: String, buttons: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(Modifier.safeDrawingPadding()) {
        val sideways = maxWidth > maxHeight
        val clock = minOf(RING_CIRCLE, maxHeight * (if (sideways) SHARE_SIDEWAYS else SHARE_UPRIGHT))
        val page = Modifier
            .fillMaxWidth()
            .heightIn(min = maxHeight)
            .verticalScroll(rememberScrollState())
            .padding(RING_INSET)
        if (sideways) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(RING_INSET),
                modifier = page,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    RingHeading(time, label, clock)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                    buttons()
                }
            }
        } else {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = page,
            ) {
                RingHeading(time, label, clock)
                Spacer(Modifier.height(40.dp))
                buttons()
            }
        }
    }
}

@Composable
private fun RingHeading(time: String, label: String, clock: Dp) {
    RingClock(time, clock)
    Spacer(Modifier.height(16.dp))
    Text(
        label,
        style = MaterialTheme.typography.headlineMedium,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
    )
}

@Composable
private fun RingClock(time: String, across: Dp) {
    val letters = with(LocalDensity.current) { (across * CLOCK_SHARE).toSp() }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(across).border(RING_STROKE, LocalLaurel.current.accent, CircleShape),
    ) {
        Text(
            time,
            style = MaterialTheme.typography.displayLarge.copy(fontSize = letters, lineHeight = letters),
            fontWeight = FontWeight.Black,
        )
    }
}

private val RING_CIRCLE = 280.dp
private val RING_STROKE = 8.dp
private val RING_INSET = 24.dp
private const val SHARE_UPRIGHT = 0.4f
private const val SHARE_SIDEWAYS = 0.6f
private const val CLOCK_SHARE = 0.27f
