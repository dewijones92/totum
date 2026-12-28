@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.kids.Album
import com.dewijones92.totum.kids.Chapter
import com.dewijones92.totum.kids.Instrument
import com.dewijones92.totum.kids.Keepsake
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.kids.Noise
import com.dewijones92.totum.kids.Words
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsMapSand
import com.dewijones92.totum.theme.KidsStarDim
import com.dewijones92.totum.theme.KidsToy

@Composable
internal fun AlbumBook(travels: Travels, look: Look) {
    var chapter by remember { mutableStateOf(travels.world) }
    val kept = Album.met(travels.voyage, chapter)
    val spoken = stringResource(R.string.kids_album)
    LaunchedEffect(Unit) { travels.sounds(Noise.CHIME) }
    chapter.look.land.let { GroundAt(it.place, look, it.night) }
    Box(Modifier.fillMaxSize().testTag(KIDS_ALBUM_TAG).semantics { contentDescription = spoken }.safeDrawingPadding()) {
        val wide = look.room.wide
        val beside = look.room.teller + EDGE * 2
        val page = if (wide) {
            Modifier.padding(start = beside, top = EDGE, end = CORNER + EDGE * 2, bottom = EDGE)
        } else {
            Modifier.padding(start = EDGE, top = CORNER + EDGE * 2, end = EDGE, bottom = beside)
        }
        Column(
            page
                .fillMaxSize()
                .shadow(6.dp, RoundedCornerShape(24.dp))
                .background(KIDS_PAPER, RoundedCornerShape(24.dp))
                .drawBehind { fold(wide) }
                .padding(EDGE),
        ) {
            Headline(chapter, travels, if (look.room.low) 40.dp else 64.dp)
            key(chapter) {
                Grid(Album.page(chapter).size, tallest = 1f, Modifier.weight(1f)) { nth, size ->
                    val side = minOf(size.width, size.height)
                    val thing = Album.page(chapter)[nth]
                    Box(Modifier.size(size), Alignment.Center) {
                        if (thing in kept) Kept(thing, side, travels, look, nth) else NotYet(thing, side, nth)
                    }
                }
            }
        }
        MangoStandsBy(look, Modifier.align(Alignment.BottomStart).padding(EDGE))
        Box(Modifier.align(Alignment.TopEnd).padding(EDGE)) { HomeButton(travels::toTheMap) }
        fun turnTo(page: Chapter) {
            Diag.log(KidsCorner.TAG, "the album turns to ${page.name.lowercase()}")
            travels.sounds(Noise.POP)
            chapter = page
        }
        val before = Modifier.align(if (wide) BiasAlignment(-1f, 0.2f) else Alignment.BottomCenter)
        val after = Modifier.align(if (wide) BiasAlignment(1f, 0.2f) else Alignment.BottomEnd)
        val away = PaddingValues(horizontal = if (wide) 8.dp else EDGE, vertical = 12.dp)
        chapter.before()?.let { WorldSign(it, forward = false, SIGN, before.padding(away)) { turnTo(it) } }
        chapter.afterIn(travels.voyage)?.let { WorldSign(it, forward = true, SIGN, after.padding(away)) { turnTo(it) } }
    }
}

@Composable
private fun Headline(chapter: Chapter, travels: Travels, high: Dp) = Row(
    Modifier.fillMaxWidth().height(high),
    verticalAlignment = Alignment.CenterVertically,
) {
    Drawn(chapter.look.drawn, high)
    Spacer(
        Modifier.weight(1f).height(high).padding(horizontal = 12.dp).drawBehind {
            val wide = minOf(size.width, size.height * 4f)
            val top = Offset((size.width - wide) / 2, size.height * 0.08f)
            rainbow(Rect(top, Size(wide, size.height * 1.8f)), travels.voyage.rainbow, seconds = 0f)
        },
    )
}

@Composable
private fun Kept(thing: Keepsake, side: Dp, travels: Travels, look: Look, nth: Int) = Greeting(
    drawn = thing.drawn,
    side = side,
    spoken = Words.written(travels.clip(thing.word.value)),
    tag = "$KIDS_KEPT_TAG$nth",
    clock = look.clock,
    onTouch = {
        val sound = if (thing.drawn == Album.THE_MELODY) Instrument.PIANO.song(travels.voyage.ownTune) else Noise.POP.sound
        travels.tell(listOf(thing.word.value), after = sound)
    },
    seed = nth,
) {
    val cake = travels.voyage.run { lastCake ?: luggage.cake }
    if (thing.drawn == Album.THE_CAKE) CakeOnAPlate(cake, Modifier.size(side)) else Drawn(thing.drawn, side)
}

@Composable
private fun NotYet(thing: Keepsake, side: Dp, nth: Int) {
    val spoken = stringResource(R.string.kids_thing_not_yet)
    Silhouette(
        drawn = if (thing.drawn == Album.THE_CAKE) "🍰" else thing.drawn,
        side = side,
        colour = KidsStarDim,
        modifier = Modifier.testTag("$KIDS_NOT_YET_TAG$nth"),
        alpha = 0.55f,
        spoken = spoken,
    )
}

private fun DrawScope.fold(wide: Boolean) {
    val (from, to) = if (wide) {
        Offset(center.x, size.height * 0.03f) to Offset(center.x, size.height * 0.97f)
    } else {
        Offset(size.width * 0.03f, center.y) to Offset(size.width * 0.97f, center.y)
    }
    drawLine(KidsMapSand, from, to, 6.dp.toPx(), alpha = 0.7f)
}

@Composable
internal fun ToTheAlbum(travels: Travels, modifier: Modifier) {
    val spoken = stringResource(R.string.kids_album)
    Spacer(
        modifier
            .testTag(KIDS_TO_THE_ALBUM_TAG)
            .semantics { contentDescription = spoken }
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
                travels.lay(Aside.Album)
            }
            .shadow(4.dp, CircleShape)
            .background(KidsLight, CircleShape)
            .drawBehind { book(travels.voyage.rainbow) },
    )
}

private fun DrawScope.book(colours: List<Float>) {
    val side = size.minDimension
    val cover = Offset(side * 0.17f, side * 0.26f)
    drawRoundRect(KidsToy, cover, Size(side * 0.66f, side * 0.5f), CornerRadius(side * 0.06f))
    listOf(0.21f, 0.51f).forEach { left ->
        val page = Offset(side * left, side * 0.29f)
        drawRoundRect(KidsLight, page, Size(side * 0.28f, side * 0.42f), CornerRadius(side * 0.03f))
    }
    val whole = colours.map { maxOf(it, 0.999f) }
    rainbow(Rect(Offset(side * 0.25f, side * 0.38f), Size(side * 0.5f, side * 0.5f)), whole)
}

internal const val KIDS_ALBUM_TAG = "kids-album"
internal const val KIDS_TO_THE_ALBUM_TAG = "kids-to-the-album"
internal const val KIDS_KEPT_TAG = "kids-kept-"
internal const val KIDS_NOT_YET_TAG = "kids-not-yet-"
