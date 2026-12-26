package com.dewijones92.totum.ui.kids

import android.graphics.Bitmap
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.diagnostics.quick.KeepOutOfReports
import com.dewijones92.totum.kids.Cut
import com.dewijones92.totum.kids.cutTo

@Composable
internal fun CutTheFace(photo: Bitmap, onCut: (Bitmap) -> Unit, onDrop: () -> Unit) {
    var cut by remember(photo) { mutableStateOf(Cut(photo.width, photo.height)) }
    KeepOutOfReports()
    AlertDialog(
        onDismissRequest = onDrop,
        title = { Text(stringResource(R.string.kids_driver_cut)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Circle(photo, { cut }) { cut = it }
                val closer = stringResource(R.string.kids_driver_closer)
                Slider(
                    value = cut.closer,
                    onValueChange = { cut = cut.seenFrom(it) },
                    valueRange = 1f..Cut.CLOSEST,
                    modifier = Modifier.semantics { contentDescription = closer },
                )
            }
        },
        confirmButton = {
            Button(onClick = { onCut(photo.cutTo(cut)) }, modifier = Modifier.testTag(KIDS_CUT_TAG)) {
                Text(stringResource(R.string.kids_driver_use))
            }
        },
        dismissButton = { TextButton(onClick = onDrop) { Text(stringResource(android.R.string.cancel)) } },
    )
}

@Composable
private fun Circle(photo: Bitmap, cut: () -> Cut, onChange: (Cut) -> Unit) {
    val drawn = remember(photo) { photo.asImageBitmap() }
    val what = stringResource(R.string.kids_driver_cut_detail)
    Spacer(
        Modifier
            .widthIn(max = 280.dp)
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(CircleShape)
            .semantics { contentDescription = what }
            .pointerInput(photo) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val now = cut()
                    onChange(now.seenFrom(now.closer * zoom).moved(pan.x / size.width, pan.y / size.height))
                }
            }
            .drawBehind {
                val now = cut()
                drawImage(
                    image = drawn,
                    srcOffset = IntOffset(now.left, now.top),
                    srcSize = IntSize(now.pixels, now.pixels),
                    dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                    filterQuality = FilterQuality.Medium,
                )
            },
    )
}

internal const val KIDS_CUT_TAG = "kids-cut"
