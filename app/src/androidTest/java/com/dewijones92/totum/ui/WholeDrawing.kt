package com.dewijones92.totum.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

/** A picture of all that stands in [Of], also where it is bigger than the screen. */
internal class WholeDrawing {
    private var layer: GraphicsLayer? = null

    @Composable
    fun Of(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
        val whole = rememberGraphicsLayer().also { layer = it }
        Box(
            modifier.drawWithContent {
                whole.record { this@drawWithContent.drawContent() }
                drawLayer(whole)
            },
        ) { content() }
    }

    fun keep(name: String) = TestShots.keep(name) {
        runBlocking(Dispatchers.Main) { checkNotNull(layer).toImageBitmap() }.asAndroidBitmap()
    }
}
