@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import com.dewijones92.totum.R
import com.dewijones92.totum.kids.Cake
import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.kids.Face
import com.dewijones92.totum.kids.Stop
import com.dewijones92.totum.kids.Topping
import com.dewijones92.totum.kids.Voyage
import com.dewijones92.totum.theme.KidsCounter
import com.dewijones92.totum.theme.KidsKitchen
import com.dewijones92.totum.theme.KidsLanterns
import com.dewijones92.totum.theme.KidsMapSand
import com.dewijones92.totum.theme.KidsMapSea
import com.dewijones92.totum.theme.KidsMeadowNear
import com.dewijones92.totum.theme.KidsMeadowSky

internal abstract class StopLook(
    val title: Int,
    val skill: Int,
    val sky: Color,
    val ground: Color,
    val mangoPlaysAPart: Boolean = false,
    val makesItsOwnMusic: Boolean = false,
) {
    @Composable
    abstract fun BoxScope.Tile(side: Dp, voyage: Voyage)

    @Composable
    abstract fun Playing(travels: Travels, look: Look)
}

internal val Stop.look: StopLook
    get() = LOOKS.getValue(this)

private val LOOKS: Map<Stop, StopLook> by lazy { Stop.entries.associateWith(::lookOf) }

@Suppress("CyclomaticComplexMethod")
private fun lookOf(stop: Stop): StopLook = when (stop) {
    Stop.PATCH -> PatchLook
    Stop.BAKERY -> BakeryLook
    Stop.FLIGHT -> FlightLook
    Stop.PARTY -> PartyLook
    Stop.DIG -> digLook
    Stop.BONES -> bonesLook
    Stop.FEED -> feedLook
    Stop.EGG -> eggLook
    Stop.BRIDGE -> bridgeLook
    Stop.BOATS -> boatsLook
    Stop.WASH -> washLook
    Stop.TOWER -> towerLook
    Stop.PIANO -> pianoLook
    Stop.GUITAR -> guitarLook
    Stop.ECHO -> echoLook
    Stop.SOUNDS -> soundsLook
    Stop.WHALES -> whalesLook
    Stop.TRACE -> traceLook
    Stop.RINGS -> ringsLook
    Stop.STARS -> starsLook
    Stop.STALL -> stallLook
    Stop.LANTERNS -> lanternsLook
    Stop.PAINTS -> paintsLook
    Stop.FEELINGS -> feelingsLook
    Stop.RAINBOW -> rainbowLook
    Stop.FIREWORKS -> fireworksLook
}

private object PatchLook :
    StopLook(R.string.kids_map_patch, R.string.kids_skill_patch, KidsMeadowSky[1], KidsMeadowNear.first()) {
    @Composable
    override fun BoxScope.Tile(side: Dp, voyage: Voyage) {
        Drawn("barn", side * 0.56f, Modifier.align(BiasAlignment(-0.1f, -0.45f)))
        Drawn("🚜", side * 0.42f, Modifier.align(BiasAlignment(-0.7f, 0.5f)))
        Drawn("pumpkin", side * 0.36f, Modifier.align(BiasAlignment(0.6f, 0.55f)))
    }

    @Composable
    override fun Playing(travels: Travels, look: Look) = PatchStop(travels, look, travels.voice)
}

private object BakeryLook :
    StopLook(R.string.kids_map_bakery, R.string.kids_skill_bakery, KidsKitchen.last(), KidsCounter.first()) {
    @Composable
    override fun BoxScope.Tile(side: Dp, voyage: Voyage) {
        val cake = voyage.luggage.cake.takeIf(Cake::baked) ?: voyage.lastCake ?: SAMPLE
        CakeOnAPlate(cake, Modifier.size(side * 0.72f).align(BiasAlignment(0f, 0.2f)))
    }

    @Composable
    override fun Playing(travels: Travels, look: Look) = BakeryStop(travels, look, travels.voice)
}

private object FlightLook :
    StopLook(
        R.string.kids_map_flight,
        R.string.kids_skill_flight,
        KidsMeadowSky[1],
        KidsMapSea,
        mangoPlaysAPart = true,
    ) {
    @Composable
    override fun BoxScope.Tile(side: Dp, voyage: Voyage) {
        Drawn("plane", side * 0.84f, Modifier.align(Alignment.Center))
        if (LocalDriver.current.driver.face != Face.NOBODY) {
            FaceInARing(side * 0.28f, Modifier.align(BiasAlignment(0.32f, -0.1f)))
        }
    }

    @Composable
    override fun Playing(travels: Travels, look: Look) = FlightStop(travels, look, travels.voice)
}

private object PartyLook :
    StopLook(
        R.string.kids_map_party,
        R.string.kids_skill_party,
        KidsMapSand,
        KidsLanterns[1],
        mangoPlaysAPart = true,
    ) {
    @Composable
    override fun BoxScope.Tile(side: Dp, voyage: Voyage) {
        Drawn("🎈", side * 0.32f, Modifier.align(BiasAlignment(-0.7f, -0.45f)))
        Drawn("temple", side * 0.6f, Modifier.align(BiasAlignment(0f, 0.3f)))
        Drawn("🎁", side * 0.28f, Modifier.align(BiasAlignment(0.65f, 0.6f)))
    }

    @Composable
    override fun Playing(travels: Travels, look: Look) = PartyStop(travels, look, travels.voice)
}

private val SAMPLE = Cake(
    layers = 2,
    toppings = listOf(Dot(0.36f, 0.3f), Dot(0.64f, 0.3f), Dot(0.5f, 0.62f)).map { Topping("🍓", it) },
    candles = 3,
)
