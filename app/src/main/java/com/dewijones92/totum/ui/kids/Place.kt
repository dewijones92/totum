package com.dewijones92.totum.ui.kids

import androidx.compose.ui.graphics.Color
import com.dewijones92.totum.kids.CountRound
import com.dewijones92.totum.kids.FindRound
import com.dewijones92.totum.kids.Game
import com.dewijones92.totum.kids.ListenRound
import com.dewijones92.totum.kids.PairsRound
import com.dewijones92.totum.kids.Round
import com.dewijones92.totum.kids.WordSet
import com.dewijones92.totum.theme.KidsCloud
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
import com.dewijones92.totum.theme.KidsNightTrack
import com.dewijones92.totum.theme.KidsSeasideLeaf
import com.dewijones92.totum.theme.KidsSeasideNear
import com.dewijones92.totum.theme.KidsSeasideSand
import com.dewijones92.totum.theme.KidsSeasideSea
import com.dewijones92.totum.theme.KidsSeasideSky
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
)

internal fun landOf(place: Place, night: Boolean): Land = when {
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
