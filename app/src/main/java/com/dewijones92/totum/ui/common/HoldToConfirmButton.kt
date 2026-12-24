package com.dewijones92.totum.ui.common

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.common.Diag

@Composable
fun HoldToConfirmButton(
    label: String,
    hint: String,
    onConfirmed: () -> Unit,
    modifier: Modifier = Modifier,
    holdMs: Int = HOLD_MS,
) {
    val hold = rememberHoldState()
    var showHint by remember { mutableStateOf(false) }
    val fill = MaterialTheme.colorScheme.primary.copy(alpha = FILL_ALPHA)
    val shape = RoundedCornerShape(8.dp)
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .testTag(HOLD_TO_CONFIRM_TAG)
                .clip(shape)
                .border(1.dp, MaterialTheme.colorScheme.outline, shape)
                .drawBehind { drawRect(fill, size = Size(size.width * hold.fraction, size.height)) }
                .holdToConfirm(
                    hold = hold,
                    holdMs = holdMs,
                    label = label,
                    onHeld = {
                        Diag.log("confirm", "\"$label\" confirmed by a ${holdMs}ms hold or an accessibility long press")
                        onConfirmed()
                    },
                    onLetGoEarly = {
                        showHint = true
                        Diag.log("confirm", "\"$label\" released before ${holdMs}ms; not confirmed")
                    },
                )
                .padding(horizontal = 14.dp, vertical = 8.dp),
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium)
        }
        if (showHint) Text(hint, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
    }
}

const val HOLD_TO_CONFIRM_TAG = "hold-to-confirm"
private const val HOLD_MS = 1500
private const val FILL_ALPHA = 0.35f
