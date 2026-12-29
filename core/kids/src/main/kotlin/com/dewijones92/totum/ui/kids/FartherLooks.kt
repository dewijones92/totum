@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import com.dewijones92.totum.kids.R
import com.dewijones92.totum.theme.KidsMeadowNear
import com.dewijones92.totum.theme.KidsMeadowSky
import com.dewijones92.totum.theme.KidsNightFar
import com.dewijones92.totum.theme.KidsNightNear
import com.dewijones92.totum.theme.KidsNightSky
import com.dewijones92.totum.theme.KidsSeasideSea
import com.dewijones92.totum.theme.KidsSeasideSky

internal val pianoLook: StopLook = Pictured(
    title = R.string.kids_map_piano,
    skill = R.string.kids_skill_piano,
    sky = KidsMeadowSky[1],
    ground = KidsMeadowNear[0],
    things = listOf(Thing("🎹", 0.72f, 0f, 0f)),
    makesItsOwnMusic = true,
) { travels, look -> PianoStop(travels, look) }

internal val guitarLook: StopLook = Pictured(
    title = R.string.kids_map_guitar,
    skill = R.string.kids_skill_guitar,
    sky = KidsMeadowSky[1],
    ground = KidsMeadowNear[0],
    things = listOf(Thing("🎸", 0.74f, 0f, 0f)),
    makesItsOwnMusic = true,
) { travels, look -> GuitarStop(travels, look) }

internal val echoLook: StopLook = Pictured(
    title = R.string.kids_map_echo,
    skill = R.string.kids_skill_echo,
    sky = KidsMeadowSky[1],
    ground = KidsMeadowNear[0],
    things = listOf(Thing("🥁", 0.56f, 0.45f, 0.45f), Thing("🐸", 0.46f, -0.6f, -0.1f)),
    makesItsOwnMusic = true,
) { travels, look -> EchoStop(travels, look) }

internal val soundsLook: StopLook = Pictured(
    title = R.string.kids_map_sounds,
    skill = R.string.kids_skill_sounds,
    sky = KidsMeadowSky[1],
    ground = KidsMeadowNear[0],
    things = listOf(Thing("👂", 0.5f, -0.5f, -0.2f), Thing("🔔", 0.5f, 0.5f, 0.3f)),
    makesItsOwnMusic = true,
) { travels, look -> SoundsStop(travels, look) }

internal val whalesLook: StopLook = Pictured(
    title = R.string.kids_map_whales,
    skill = R.string.kids_skill_whales,
    sky = KidsSeasideSky[1],
    ground = KidsSeasideSea[0],
    things = listOf(Thing("🐳", 0.66f, -0.3f, 0.2f), Thing("🐟", 0.32f, 0.75f, -0.2f)),
) { travels, look -> WhalesStop(travels, look) }

internal val traceLook: StopLook = Pictured(
    title = R.string.kids_map_trace,
    skill = R.string.kids_skill_trace,
    sky = KidsSeasideSky[1],
    ground = KidsSeasideSea[0],
    things = listOf(Thing("boat red", 0.56f, -0.4f, -0.05f), Thing("🐚", 0.3f, 0.65f, 0.55f)),
) { travels, look -> TraceStop(travels, look) }

internal val ringsLook: StopLook = Pictured(
    title = R.string.kids_map_rings,
    skill = R.string.kids_skill_rings,
    sky = KidsSeasideSky[0],
    ground = KidsSeasideSea[0],
    things = listOf(Thing("plane", 0.8f, 0f, -0.1f)),
) { travels, look -> RingsStop(travels, look) }

internal val starsLook: StopLook = Pictured(
    title = R.string.kids_map_stars,
    skill = R.string.kids_skill_stars,
    sky = KidsNightSky[1],
    ground = KidsNightFar[0],
    things = listOf(
        Thing("⭐", 0.42f, -0.45f, -0.5f),
        Thing("⭐", 0.3f, 0.6f, -0.2f),
        Thing("⭐", 0.36f, 0f, 0.6f),
    ),
) { travels, look -> StarsStop(travels, look) }

internal val stallLook: StopLook = Pictured(
    title = R.string.kids_map_stall,
    skill = R.string.kids_skill_stall,
    sky = KidsNightSky[1],
    ground = KidsNightFar[0],
    things = listOf(Thing("stall", 0.74f, -0.1f, 0f), Thing("🍎", 0.3f, 0.75f, 0.6f)),
) { travels, look -> StallStop(travels, look) }

internal val lanternsLook: StopLook = Pictured(
    title = R.string.kids_map_lanterns,
    skill = R.string.kids_skill_lanterns,
    sky = KidsNightSky[1],
    ground = KidsNightFar[0],
    things = listOf(
        Thing("🏮", 0.44f, -0.65f, -0.3f),
        Thing("🏮", 0.5f, 0f, 0.1f),
        Thing("🏮", 0.44f, 0.65f, -0.3f),
    ),
) { travels, look -> LanternsStop(travels, look) }

internal val paintsLook: StopLook = Pictured(
    title = R.string.kids_map_paints,
    skill = R.string.kids_skill_paints,
    sky = KidsNightSky[1],
    ground = KidsNightFar[0],
    things = listOf(
        Thing("🔴", 0.42f, -0.55f, -0.35f),
        Thing("🟡", 0.42f, 0.55f, -0.35f),
        Thing("🟠", 0.48f, 0f, 0.55f),
    ),
) { travels, look -> PaintsStop(travels, look) }

internal val feelingsLook: StopLook = Pictured(
    title = R.string.kids_map_feelings,
    skill = R.string.kids_skill_feelings,
    sky = KidsNightSky[1],
    ground = KidsNightFar[0],
    things = listOf(Thing("😢", 0.46f, -0.55f, 0.1f), Thing("😀", 0.52f, 0.45f, 0.1f)),
) { travels, look -> FeelingsStop(travels, look) }

internal val rainbowLook: StopLook = Pictured(
    title = R.string.kids_map_rainbow,
    skill = R.string.kids_skill_rainbow,
    sky = KidsMeadowSky[1],
    ground = KidsMeadowNear[0],
    things = listOf(Thing("🌈", 0.8f, 0f, 0f), Thing("🚂", 0.36f, 0f, 0.75f)),
) { travels, look -> RainbowStop(travels, look) }

internal val fireworksLook: StopLook = Pictured(
    title = R.string.kids_map_fireworks,
    skill = R.string.kids_skill_fireworks,
    sky = KidsNightSky[0],
    ground = KidsNightNear[0],
    things = listOf(Thing("🎆", 0.62f, 0f, -0.4f), Thing("🎂", 0.38f, 0f, 0.7f)),
    makesItsOwnMusic = true,
) { travels, look -> FireworksStop(travels, look) }
