package com.dewijones92.totum.ui.kids

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.drawable.Drawable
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
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.drawable.toBitmap
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.theme.KidsInk

internal object KidsPictures {
    private const val HELD = 48
    private const val JOINS_NOTHING = 0xFE0F
    private const val OWN_SIDE = 512
    val OWN = mapOf(
        "temple" to R.drawable.kids_temple,
        "temple lit" to R.drawable.kids_temple_lit,
        "castle" to R.drawable.kids_castle,
        "barn" to R.drawable.kids_barn,
        "pumpkin" to R.drawable.kids_pumpkin,
        "plane" to R.drawable.kids_plane,
        "stall" to R.drawable.kids_stall,
        "trailer" to R.drawable.kids_trailer,
        "bowl" to R.drawable.kids_bowl,
        "oven" to R.drawable.kids_oven,
        "oven hot" to R.drawable.kids_oven_hot,
        "shell" to R.drawable.kids_shell,
        "circle" to R.drawable.kids_circle,
        "square" to R.drawable.kids_square,
        "triangle" to R.drawable.kids_triangle,
        "bridge" to R.drawable.kids_bridge,
        "skull" to R.drawable.kids_skull,
        "neck" to R.drawable.kids_neck,
        "ribs" to R.drawable.kids_ribs,
        "tail" to R.drawable.kids_tail,
        "legs" to R.drawable.kids_legs,
        "boat red" to R.drawable.kids_boat_red,
        "boat yellow" to R.drawable.kids_boat_yellow,
        "boat green" to R.drawable.kids_boat_green,
        "boat blue" to R.drawable.kids_boat_blue,
    )
    private val held = LruCache<String, ImageBitmap>(HELD)

    fun fileOf(drawn: String): String = drawn.codePoints().toArray()
        .filter { it != JOINS_NOTHING }
        .joinToString("-", prefix = "kids/pictures/", postfix = ".webp") { it.toString(radix = 16) }

    fun of(context: Context, drawn: String): ImageBitmap? = held[drawn] ?: read(context, drawn)?.also {
        held.put(drawn, it)
    }

    private fun drawable(context: Context, id: Int): Drawable =
        checkNotNull(ResourcesCompat.getDrawable(context.resources, id, context.theme))

    private fun read(context: Context, drawn: String): ImageBitmap? = runCatching {
        val own = OWN[drawn]
        when {
            drawn == MANGO_DRAWN -> mangoPicture(OWN_SIDE)
            own != null -> drawable(context, own).toBitmap(OWN_SIDE, OWN_SIDE).asImageBitmap()
            else -> context.assets.open(fileOf(drawn)).use(BitmapFactory::decodeStream).asImageBitmap()
        }
    }.onFailure { Diag.warn(KidsCorner.TAG, "no picture for $drawn; its emoji is shown", it) }.getOrNull()
}

@Composable
internal fun rememberPicture(drawn: String): ImageBitmap? {
    val context = LocalContext.current
    return remember(drawn) { KidsPictures.of(context, drawn) }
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
