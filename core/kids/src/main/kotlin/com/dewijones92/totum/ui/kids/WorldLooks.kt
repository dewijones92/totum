@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import com.dewijones92.totum.kids.R
import com.dewijones92.totum.kids.Voyage
import com.dewijones92.totum.theme.KidsMapSea
import com.dewijones92.totum.theme.KidsSeasideSand
import com.dewijones92.totum.theme.KidsSeasideSky
import com.dewijones92.totum.theme.KidsValleyMid
import com.dewijones92.totum.theme.KidsValleySky

internal class Thing(val drawn: String, val share: Float, val x: Float, val y: Float)

internal class Pictured(
    title: Int,
    skill: Int,
    sky: Color,
    ground: Color,
    private val things: List<Thing>,
    makesItsOwnMusic: Boolean = false,
    private val plays: @Composable (Travels, Look) -> Unit,
) : StopLook(title, skill, sky, ground, makesItsOwnMusic = makesItsOwnMusic) {
    @Composable
    override fun BoxScope.Tile(side: Dp, voyage: Voyage) =
        things.forEach { Drawn(it.drawn, side * it.share, Modifier.align(BiasAlignment(it.x, it.y))) }

    @Composable
    override fun Playing(travels: Travels, look: Look) = plays(travels, look)
}

internal val digLook: StopLook = Pictured(
    title = R.string.kids_map_dig,
    skill = R.string.kids_skill_dig,
    sky = KidsValleySky[1],
    ground = KidsSeasideSand[1],
    things = listOf(Thing("🌋", 0.5f, -0.6f, -0.35f), Thing("🦴", 0.52f, 0.4f, 0.5f)),
) { travels, look -> DigStop(travels, look) }

internal val bonesLook: StopLook = Pictured(
    title = R.string.kids_map_bones,
    skill = R.string.kids_skill_bones,
    sky = KidsValleySky[1],
    ground = KidsSeasideSand[1],
    things = listOf(Thing("ribs", 0.56f, 0.5f, 0.2f), Thing("skull", 0.46f, -0.6f, 0f)),
) { travels, look -> BonesStop(travels, look) }

internal val feedLook: StopLook = Pictured(
    title = R.string.kids_map_feed,
    skill = R.string.kids_skill_feed,
    sky = KidsValleySky[2],
    ground = KidsValleyMid[0],
    things = listOf(
        Thing("🦖", 0.66f, -0.3f, 0.1f),
        Thing("🍌", 0.3f, 0.7f, -0.3f),
        Thing("🥕", 0.3f, 0.7f, 0.5f),
    ),
) { travels, look -> FeedStop(travels, look) }

internal val eggLook: StopLook = Pictured(
    title = R.string.kids_map_egg,
    skill = R.string.kids_skill_egg,
    sky = KidsValleySky[2],
    ground = KidsValleyMid[0],
    things = listOf(Thing("🥚", 0.6f, 0f, 0.3f)),
) { travels, look -> EggStop(travels, look) }

internal val bridgeLook: StopLook = Pictured(
    title = R.string.kids_map_bridge,
    skill = R.string.kids_skill_bridge,
    sky = KidsSeasideSky[1],
    ground = KidsMapSea,
    things = listOf(Thing("bridge", 0.9f, 0f, 0.7f), Thing("🚂", 0.4f, 0.1f, -0.35f)),
) { travels, look -> BridgeStop(travels, look) }

internal val boatsLook: StopLook = Pictured(
    title = R.string.kids_map_boats,
    skill = R.string.kids_skill_boats,
    sky = KidsSeasideSky[1],
    ground = KidsMapSea,
    things = listOf(
        Thing("boat yellow", 0.42f, 0f, -0.55f),
        Thing("boat red", 0.44f, -0.65f, 0.35f),
        Thing("boat blue", 0.44f, 0.65f, 0.35f),
    ),
) { travels, look -> BoatsStop(travels, look) }

internal val washLook: StopLook = Pictured(
    title = R.string.kids_map_wash,
    skill = R.string.kids_skill_wash,
    sky = KidsSeasideSky[1],
    ground = KidsSeasideSand[0],
    things = listOf(Thing("🚂", 0.6f, -0.2f, -0.1f), Thing("🧼", 0.4f, 0.6f, 0.65f)),
) { travels, look -> WashStop(travels, look) }

internal val towerLook: StopLook = Pictured(
    title = R.string.kids_map_tower,
    skill = R.string.kids_skill_tower,
    sky = KidsSeasideSky[1],
    ground = KidsSeasideSand[0],
    things = listOf(Thing("castle", 0.76f, 0f, 0.2f)),
) { travels, look -> TowerStop(travels, look) }
