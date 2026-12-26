package com.dewijones92.totum.ui.kids

import android.content.res.AssetManager
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.theme.KidsInk

internal object KidsPictures {
    private const val HELD = 48
    private const val JOINS_NOTHING = 0xFE0F
    private val held = LruCache<String, ImageBitmap>(HELD)

    fun fileOf(drawn: String): String = drawn.codePoints().toArray()
        .filter { it != JOINS_NOTHING }
        .joinToString("-", prefix = "kids/pictures/", postfix = ".webp") { it.toString(radix = 16) }

    fun of(assets: AssetManager, drawn: String): ImageBitmap? = held[drawn] ?: read(assets, drawn)?.also {
        held.put(drawn, it)
    }

    private fun read(assets: AssetManager, drawn: String): ImageBitmap? = runCatching {
        assets.open(fileOf(drawn)).use(BitmapFactory::decodeStream).asImageBitmap()
    }.onFailure { Diag.warn(KidsCorner.TAG, "no picture for $drawn; its emoji is shown", it) }.getOrNull()
}

@Composable
internal fun rememberPicture(drawn: String): ImageBitmap? {
    val assets = LocalContext.current.assets
    return remember(drawn) { KidsPictures.of(assets, drawn) }
}

@Composable
internal fun Drawn(drawn: String, height: Dp, modifier: Modifier = Modifier) {
    val picture = rememberPicture(drawn)
    if (picture == null) return Letters(drawn, height, modifier)
    Image(
        bitmap = picture,
        contentDescription = null,
        filterQuality = FilterQuality.High,
        modifier = modifier.size(height),
    )
}

@Composable
internal fun Letters(text: String, height: Dp, modifier: Modifier = Modifier, colour: Color = KidsInk) {
    val size = with(LocalDensity.current) { height.toSp() }
    Text(
        text = text,
        fontSize = size,
        lineHeight = size,
        fontWeight = FontWeight.ExtraBold,
        color = colour,
        textAlign = TextAlign.Center,
        softWrap = false,
        modifier = modifier.clearAndSetSemantics {},
    )
}
