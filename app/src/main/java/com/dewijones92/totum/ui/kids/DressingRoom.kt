@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.kids.mango.Bones
import com.dewijones92.totum.kids.mango.Treasure
import com.dewijones92.totum.kids.mango.draw
import com.dewijones92.totum.theme.KidsKitchen
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsMapSand
import com.dewijones92.totum.theme.KidsSun

@Composable
internal fun DressingRoom(travels: Travels, look: Look) = Box(
    Modifier.fillMaxSize().background(Brush.verticalGradient(KidsKitchen)).safeDrawingPadding(),
) {
    OnABoard { board ->
        val aside = board.wide > board.high
        val low = look.room.low
        val thing = maxOf(board.share(if (aside) 0.19f else 0.2f), 64.dp)
        val mango = board.share(if (low) 0.85f else if (aside) 0.95f else 0.9f)
        if (aside) {
            val start = if (board.wide > board.high * 1.4f) EDGE * 3 else EDGE
            val place = Modifier.align(Alignment.CenterStart).padding(start = start)
            Dressed(look, place.size(mango, mango * HIGH_TO_WIDE))
            val beside = Modifier.align(Alignment.CenterEnd).padding(end = CORNER + EDGE)
            Things(travels, thing, across = if (low) 3 else 2, beside)
        } else {
            Dressed(look, Modifier.align(Alignment.TopCenter).padding(top = CORNER).size(mango, mango * HIGH_TO_WIDE))
            Things(travels, thing, across = 4, Modifier.align(Alignment.BottomCenter).padding(bottom = EDGE * 2))
        }
        Box(Modifier.align(Alignment.TopEnd).padding(EDGE)) { HomeButton(travels::toTheMap) }
    }
}

@Composable
private fun Dressed(look: Look, modifier: Modifier) {
    val mascot = LocalMango.current ?: return
    MangoHere(mascot, look.clock, modifier, spoken = stringResource(R.string.kids_mango)) {}
}

@Composable
private fun Things(travels: Travels, side: Dp, across: Int, modifier: Modifier) =
    Column(modifier, Arrangement.spacedBy(12.dp)) {
        Treasure.entries.chunked(across).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { Thing(it, travels, side) }
            }
        }
    }

@Composable
private fun Thing(treasure: Treasure, travels: Travels, side: Dp) {
    val wardrobe = travels.voyage.wardrobe
    val here = treasure in wardrobe.box
    val worn = wardrobe.wears(treasure)
    val name = stringResource(if (here) treasure.title else R.string.kids_thing_not_yet)
    Box(
        Modifier
            .size(side)
            .testTag("$KIDS_THING_TAG${treasure.name.lowercase()}")
            .semantics {
                contentDescription = name
                selected = worn
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = here,
                role = Role.Button,
            ) { travels.dress(treasure) }
            .alpha(if (here) 1f else 0.4f)
            .shadow(if (here) 4.dp else 0.dp, CircleShape)
            .background(if (worn) KidsSun else KidsLight, CircleShape),
    ) { if (here) ThingDrawn(treasure) else Spacer(Modifier.align(Alignment.Center).size(side * 0.2f).dot()) }
}

@Composable
private fun BoxScope.ThingDrawn(treasure: Treasure) {
    val pen = remember { MangoPen() }
    Spacer(
        Modifier.align(Alignment.Center).fillMaxSize().drawBehind {
            val larger = size.width / 250f
            withTransform({
                translate(center.x, center.y)
                scale(larger, larger, Offset.Zero)
            }) { pen.on(this) { treasure.draw(this) } }
        },
    )
}

private fun Modifier.dot() = background(KidsMapSand, CircleShape)

@Composable
internal fun ToTheBox(travels: Travels, modifier: Modifier) {
    val spoken = stringResource(R.string.kids_box)
    val shown = travels.voyage.wardrobe.box.lastOrNull() ?: return
    Box(
        modifier
            .testTag(KIDS_BOX_TAG)
            .semantics { contentDescription = spoken }
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
                travels.lay(Aside.Dressing)
            }
            .shadow(4.dp, CircleShape)
            .background(KidsLight, CircleShape),
    ) { ThingDrawn(shown) }
}

private val Treasure.title: Int
    get() = when (this) {
        Treasure.DRIVERS_CAP -> R.string.kids_thing_cap
        Treasure.BAKERS_HAT -> R.string.kids_thing_bakers_hat
        Treasure.GOGGLES -> R.string.kids_thing_goggles
        Treasure.CROWN -> R.string.kids_thing_crown
        Treasure.STRAW_HAT -> R.string.kids_thing_straw_hat
        Treasure.WOODEN_SPOON -> R.string.kids_thing_spoon
        Treasure.SUNGLASSES -> R.string.kids_thing_sunglasses
        Treasure.TINY_GUITAR -> R.string.kids_thing_guitar
    }

internal const val KIDS_THING_TAG = "kids-thing-"
internal const val KIDS_BOX_TAG = "kids-box"
private const val HIGH_TO_WIDE = Bones.HIGH / Bones.WIDE
