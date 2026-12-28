package com.dewijones92.totum.ui.kids

import androidx.compose.ui.graphics.Color
import com.dewijones92.totum.R
import com.dewijones92.totum.kids.Chapter
import com.dewijones92.totum.kids.Passenger
import com.dewijones92.totum.kids.Tune
import com.dewijones92.totum.kids.WordId
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsMapGrass
import com.dewijones92.totum.theme.KidsMapIsland
import com.dewijones92.totum.theme.KidsMapSand
import com.dewijones92.totum.theme.KidsMapSea
import com.dewijones92.totum.theme.KidsMountain
import com.dewijones92.totum.theme.KidsMountainFar
import com.dewijones92.totum.theme.KidsSeasideSand
import com.dewijones92.totum.theme.KidsSeasideSea
import com.dewijones92.totum.theme.KidsValleyFar
import com.dewijones92.totum.theme.KidsValleyMid

internal class ChapterLook(
    val drawn: String,
    val title: Int,
    val tune: Tune,
    val scenes: Scenes,
    val land: ChapterLand,
)

internal class Scenes(
    val opens: List<Passenger.Ours>,
    val closes: List<Passenger.Ours>,
    val made: String,
    val guests: List<String>,
)

internal class ChapterLand(
    val place: Place,
    val colours: MapColours,
    val landmark: String,
    val peaks: List<List<Color>> = emptyList(),
    val afloat: List<String> = emptyList(),
    val flies: Boolean = false,
)

internal class MapColours(val ground: Color, val water: Color, val shore: Color, val island: Color)

internal val Chapter.look: ChapterLook
    get() = when (this) {
        Chapter.BIRTHDAY -> birthday
        Chapter.VALLEY -> valley
        Chapter.HARBOUR -> harbour
    }

private fun shown(vararg things: Pair<String, String>) = things.map { (drawn, word) ->
    Passenger.Ours(drawn, WordId(word))
}

private val birthday = ChapterLook(
    drawn = "🎂",
    title = R.string.kids_chapter_birthday,
    tune = Tune.BIRTHDAY,
    scenes = Scenes(
        opens = shown(
            "pumpkin" to "pumpkin",
            "🍰" to "cake",
            "plane" to "aeroplane",
            "👵" to "grandma",
            "🎂" to "happy-birthday",
        ),
        closes = shown("🔴" to "red", "🎂" to "happy-birthday"),
        made = "🎂",
        guests = listOf("👵", "👴"),
    ),
    land = ChapterLand(
        place = Place.MEADOW,
        colours = MapColours(KidsMapGrass, KidsMapSea, KidsMapSand, KidsMapIsland),
        landmark = "castle",
        peaks = listOf(KidsMountainFar, KidsMountainFar, KidsMountain),
        flies = true,
    ),
)

private val valley = ChapterLook(
    drawn = "🦕",
    title = R.string.kids_chapter_valley,
    tune = Tune.VALLEY,
    scenes = Scenes(
        opens = shown("🌋" to "volcano", "🦴" to "bone", "🥚" to "egg", "🦕" to "dinosaur"),
        closes = shown("🟠" to "orange", "🦕" to "dinosaur"),
        made = "🦕",
        guests = listOf("🦖", "🦆"),
    ),
    land = ChapterLand(
        place = Place.VALLEY,
        colours = MapColours(KidsSeasideSand[1], KidsValleyMid[0], KidsValleyMid[1], KidsValleyMid[0]),
        landmark = "🌋",
        peaks = List(size = 3) { KidsValleyFar },
        afloat = listOf("🦕", "🦖"),
    ),
)

private val harbour = ChapterLook(
    drawn = "castle",
    title = R.string.kids_chapter_harbour,
    tune = Tune.HARBOUR,
    scenes = Scenes(
        opens = shown("bridge" to "bridge", "⛵" to "boat", "🧼" to "soap", "castle" to "castle"),
        closes = shown("🟡" to "yellow", "castle" to "castle"),
        made = "castle",
        guests = listOf("⛵", "🐟"),
    ),
    land = ChapterLand(
        place = Place.SEASIDE,
        colours = MapColours(KidsSeasideSand[0], KidsSeasideSea[0], KidsLight, KidsMapIsland),
        landmark = "castle",
        afloat = listOf("⛵", "🐳"),
    ),
)
