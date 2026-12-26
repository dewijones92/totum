@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import com.dewijones92.totum.kids.CountRound
import com.dewijones92.totum.kids.FindRound
import com.dewijones92.totum.kids.Game
import com.dewijones92.totum.kids.ListenRound
import com.dewijones92.totum.kids.PairsRound
import com.dewijones92.totum.kids.Round
import com.dewijones92.totum.kids.WordSet
import com.dewijones92.totum.theme.KidsCloud
import com.dewijones92.totum.theme.KidsDusk
import com.dewijones92.totum.theme.KidsEveningCloud
import com.dewijones92.totum.theme.KidsEveningSky
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsMeadowFar
import com.dewijones92.totum.theme.KidsMeadowLeaf
import com.dewijones92.totum.theme.KidsMeadowMid
import com.dewijones92.totum.theme.KidsMeadowNear
import com.dewijones92.totum.theme.KidsMeadowPetals
import com.dewijones92.totum.theme.KidsMeadowSky
import com.dewijones92.totum.theme.KidsMeadowTrack
import com.dewijones92.totum.theme.KidsNightCloud
import com.dewijones92.totum.theme.KidsNightFar
import com.dewijones92.totum.theme.KidsNightLeaf
import com.dewijones92.totum.theme.KidsNightMid
import com.dewijones92.totum.theme.KidsNightNear
import com.dewijones92.totum.theme.KidsNightPetals
import com.dewijones92.totum.theme.KidsNightSky
import com.dewijones92.totum.theme.KidsNightSnow
import com.dewijones92.totum.theme.KidsNightTrack
import com.dewijones92.totum.theme.KidsRainCloud
import com.dewijones92.totum.theme.KidsRainSky
import com.dewijones92.totum.theme.KidsSeasideLeaf
import com.dewijones92.totum.theme.KidsSeasideNear
import com.dewijones92.totum.theme.KidsSeasideSand
import com.dewijones92.totum.theme.KidsSeasideSea
import com.dewijones92.totum.theme.KidsSeasideSky
import com.dewijones92.totum.theme.KidsSnow
import com.dewijones92.totum.theme.KidsSnowShade
import com.dewijones92.totum.theme.KidsSnowSky
import com.dewijones92.totum.theme.KidsSnowSmoke
import com.dewijones92.totum.theme.KidsValleyFar
import com.dewijones92.totum.theme.KidsValleyLeaf
import com.dewijones92.totum.theme.KidsValleyMid
import com.dewijones92.totum.theme.KidsValleyNear
import com.dewijones92.totum.theme.KidsValleySky
import com.dewijones92.totum.theme.KidsValleyTrack

internal enum class Place { MEADOW, VALLEY, SEASIDE }

internal data class Land(
    val sky: List<Color>,
    val far: List<Color>,
    val mid: List<Color>,
    val near: List<Color>,
    val leaf: List<Color>,
    val petals: List<Color>,
    val track: Color,
    val cloud: Color,
    val snow: Color? = null,
    val smoke: Color = KidsLight,
)

internal fun landOf(place: Place, air: Air): Land {
    val land = inTheSun(place, air.night)
    return when (air.weather) {
        Weather.SUN -> land
        Weather.RAIN -> land.copy(
            sky = if (air.night) land.sky else KidsRainSky,
            cloud = lerp(land.cloud, KidsRainCloud, if (air.night) 0.2f else 0.7f),
        )
        Weather.SNOW -> land.underSnow(place, air.night)
        Weather.EVENING -> if (air.night) land else land.atDusk()
    }
}

private fun Land.underSnow(place: Place, night: Boolean): Land {
    val snow = if (night) KidsNightSnow else KidsSnow
    val shade = if (night) lerp(KidsNightSnow, KidsNightNear.last(), 0.45f) else KidsSnowShade
    return copy(
        sky = if (night) sky else KidsSnowSky,
        far = if (place == Place.SEASIDE) far else listOf(lerp(far.first(), snow, 0.6f), lerp(far.last(), shade, 0.6f)),
        mid = listOf(snow, shade),
        near = listOf(snow, shade),
        leaf = listOf(lerp(leaf.first(), snow, 0.55f), lerp(leaf.last(), shade, 0.45f)),
        petals = listOf(snow, shade),
        snow = snow,
        smoke = KidsSnowSmoke,
    )
}

private fun Land.atDusk(): Land = copy(
    sky = KidsEveningSky,
    far = far.toward(KidsDusk, 0.45f),
    mid = mid.toward(KidsDusk, 0.3f),
    near = near.toward(KidsDusk, 0.25f),
    leaf = leaf.toward(KidsDusk, 0.3f),
    cloud = KidsEveningCloud,
)

private fun List<Color>.toward(other: Color, share: Float): List<Color> = map { lerp(it, other, share) }

private fun inTheSun(place: Place, night: Boolean): Land = when {
    night -> Land(
        sky = KidsNightSky,
        far = KidsNightFar,
        mid = KidsNightMid,
        near = KidsNightNear,
        leaf = KidsNightLeaf,
        petals = KidsNightPetals,
        track = KidsNightTrack,
        cloud = KidsNightCloud,
    )
    place == Place.VALLEY -> Land(
        sky = KidsValleySky,
        far = KidsValleyFar,
        mid = KidsValleyMid,
        near = KidsValleyNear,
        leaf = KidsValleyLeaf,
        petals = KidsMeadowPetals,
        track = KidsValleyTrack,
        cloud = KidsCloud,
    )
    place == Place.SEASIDE -> Land(
        sky = KidsSeasideSky,
        far = KidsSeasideSea,
        mid = KidsSeasideSand,
        near = KidsSeasideNear,
        leaf = KidsSeasideLeaf,
        petals = KidsMeadowPetals,
        track = KidsMeadowTrack,
        cloud = KidsCloud,
    )
    else -> Land(
        sky = KidsMeadowSky,
        far = KidsMeadowFar,
        mid = KidsMeadowMid,
        near = KidsMeadowNear,
        leaf = KidsMeadowLeaf,
        petals = KidsMeadowPetals,
        track = KidsMeadowTrack,
        cloud = KidsCloud,
    )
}

internal fun placeOf(round: Round): Place = when (round) {
    is ListenRound -> placeOf(round.pictures.first().word.set)
    is FindRound -> placeOf(round.questions.first().target.word.set)
    is PairsRound -> placeOf(round.cards.first().word.set)
    is CountRound -> if (round.thing == "🦕") Place.VALLEY else Place.SEASIDE
}

internal fun placeOf(game: Game): Place = when (game) {
    Game.LISTEN, Game.PAIRS -> Place.MEADOW
    Game.FIND -> Place.VALLEY
    Game.COUNT -> Place.SEASIDE
}

private fun placeOf(set: WordSet): Place = when (set) {
    WordSet.DINOSAURS -> Place.VALLEY
    WordSet.VEHICLES, WordSet.COLOURS -> Place.SEASIDE
    WordSet.ANIMALS, WordSet.NUMBERS, WordSet.FOOD, WordSet.FAMILY, WordSet.BODY -> Place.MEADOW
}
