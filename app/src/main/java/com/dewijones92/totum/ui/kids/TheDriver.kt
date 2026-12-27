@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dewijones92.totum.kids.DriverSeen
import com.dewijones92.totum.kids.Face
import com.dewijones92.totum.theme.KidsGold
import com.dewijones92.totum.theme.KidsInk
import com.dewijones92.totum.theme.KidsJumpers
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsMeadowSky
import com.dewijones92.totum.theme.KidsWheel

internal val LocalDriver = compositionLocalOf { DriverSeen() }

internal class Crew(val face: ImageBitmap?, val photo: Boolean, val name: TextLayoutResult?)

@Composable
internal fun rememberCrew(): Crew {
    val seen = LocalDriver.current
    val animal = seen.driver.animal?.takeIf { seen.driver.face == Face.ANIMAL }?.let { rememberPicture(it) }
    val measurer = rememberTextMeasurer()
    return remember(seen, animal, measurer) {
        Crew(
            face = seen.photo?.asImageBitmap() ?: animal,
            photo = seen.photo != null,
            name = seen.driver.name.trim().takeIf(String::isNotEmpty)
                ?.let { measurer.measure(it, LETTERS, softWrap = false) },
        )
    }
}

internal fun DrawScope.drawCrew(crew: Crew, foot: Offset, side: Float, golden: Boolean = false) {
    drawDriverFace(crew, foot + Offset(side * 0.247f, -side * 0.64f), side * 0.2f, golden)
    crew.name?.let { name ->
        val plate = Rect(foot + Offset(-side * 0.31f, -side * 0.47f), Size(side * 0.7f, side * 0.2f))
        drawRoundRect(KidsLight, plate.topLeft, plate.size, CornerRadius(plate.height * 0.35f))
        drawName(name, plate.deflate(plate.height * 0.1f))
    }
}

internal fun DrawScope.drawDriverFace(crew: Crew, middle: Offset, round: Float, golden: Boolean = false) {
    val face = crew.face ?: return
    if (golden) drawCircle(KidsGold, round * 1.24f, middle)
    drawCircle(KidsLight, round * 1.14f, middle)
    drawFace(face, middle, round, crew.photo)
}

private fun DrawScope.drawFace(face: ImageBitmap, middle: Offset, round: Float, photo: Boolean) {
    val window = Path().apply { addOval(Rect(middle, round)) }
    clipPath(window) {
        val side = if (photo) round * 2 else round * 1.8f
        picture(face, middle + Offset(0f, side / 2), side)
    }
}

internal fun DrawScope.drawName(name: TextLayoutResult, inside: Rect) {
    val scale = minOf(inside.width / name.size.width, inside.height / name.size.height)
    val at = inside.center - Offset(name.size.width * scale / 2, name.size.height * scale / 2)
    withTransform({
        translate(at.x, at.y)
        scale(scale, scale, Offset.Zero)
    }) { drawText(name) }
}

@Composable
internal fun WhoDrives(room: Room, modifier: Modifier = Modifier) {
    if (!LocalDriver.current.driver.there) return
    val tagged = modifier.testTag(KIDS_DRIVER_TAG)
    if (room.wide) {
        Column(tagged, Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
            FaceInARing(56.dp)
            NameOnAPlate(Modifier.size(68.dp, 24.dp))
        }
    } else {
        Row(tagged.padding(top = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            FaceInARing(60.dp)
            NameOnAPlate(Modifier.weight(1f, fill = false).size(148.dp, 44.dp))
        }
    }
}

@Composable
internal fun DriverInWindow(
    side: Dp,
    tag: String,
    modifier: Modifier = Modifier,
    golden: Boolean = false,
) {
    if (LocalDriver.current.driver.face == Face.NOBODY) return
    val rim = if (golden) KidsGold else KidsLight
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(side)
            .testTag(tag)
            .background(KidsMeadowSky[1], CircleShape)
            .border(side * 0.08f, rim, CircleShape),
    ) {
        FaceInARing(side * 0.88f)
    }
}

@Composable
internal fun DriverAtTheParty(
    side: Dp,
    clock: FloatState,
    dances: Boolean,
    modifier: Modifier = Modifier,
) {
    val seen = LocalDriver.current
    if (seen.driver.face == Face.NOBODY) return
    val name = seen.driver.name.trim()
    Box(
        contentAlignment = Alignment.TopCenter,
        modifier = modifier
            .testTag(KIDS_PARTY_DRIVER_TAG)
            .semantics { if (name.isNotEmpty()) contentDescription = name }
            .posed {
                val seconds = clock.floatValue
                val moved = if (dances) (seconds * 0.5f + 0.37f) % 1f * 0.999f else 1f
                poseOf(Manner.HOP, moved, seconds, seed = 7)
            },
    ) {
        Spacer(Modifier.size(side, side * TALL_GUEST).drawBehind { driverJumper(KidsJumpers[1]) })
        FaceInARing(side)
    }
}

@Composable
internal fun FaceInARing(side: Dp, modifier: Modifier = Modifier) {
    val seen = LocalDriver.current
    val photo = remember(seen) { seen.photo?.asImageBitmap() }
    if (seen.driver.face == Face.NOBODY) return
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(side)
            .shadow(3.dp, CircleShape)
            .background(KidsLight, CircleShape)
            .padding(side * 0.06f),
    ) {
        if (photo != null) {
            Image(
                bitmap = photo,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(CircleShape),
            )
        } else {
            seen.driver.animal?.let { Drawn(it, side * 0.78f) }
        }
    }
}

@Composable
private fun NameOnAPlate(modifier: Modifier) {
    val crew = rememberCrew()
    val name = LocalDriver.current.driver.name
    val written = crew.name ?: return
    Spacer(
        modifier
            .semantics { contentDescription = name }
            .background(KIDS_PAPER, CircleShape)
            .drawBehind { drawName(written, Rect(Offset.Zero, size).deflate(size.height * 0.12f)) },
    )
}

private fun DrawScope.driverJumper(jumper: Color) {
    val wide = size.width
    listOf(0.36f, 0.64f).forEach { x ->
        drawOval(KidsWheel, Offset(wide * (x - 0.13f), size.height - wide * 0.14f), Size(wide * 0.26f, wide * 0.14f))
    }
    val top = wide * 0.78f
    val body = Size(wide * 0.76f, size.height - top - wide * 0.07f)
    drawRoundRect(jumper, Offset(wide * 0.12f, top), body, CornerRadius(wide * 0.3f))
    val hem = Offset(wide * 0.2f, top + body.height * 0.62f)
    drawRoundRect(KidsLight, hem, Size(wide * 0.6f, wide * 0.07f), CornerRadius(wide * 0.035f), alpha = 0.6f)
}

internal const val KIDS_DRIVER_TAG = "kids-driver"
internal const val KIDS_PLANE_DRIVER_TAG = "kids-plane-driver"
internal const val KIDS_TRACTOR_DRIVER_TAG = "kids-tractor-driver"
internal const val KIDS_BAKERY_DRIVER_TAG = "kids-bakery-driver"
internal const val KIDS_PARTY_DRIVER_TAG = "kids-party-driver"
private val LETTERS = TextStyle(color = KidsInk, fontSize = 40.sp, fontWeight = FontWeight.ExtraBold)
