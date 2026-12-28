package com.dewijones92.totum.ui.kids

import com.dewijones92.totum.R
import com.dewijones92.totum.kids.Chapter
import com.dewijones92.totum.kids.Passenger
import com.dewijones92.totum.kids.Tune
import com.dewijones92.totum.kids.WordId

internal class ChapterLook(
    val drawn: String,
    val title: Int,
    val tune: Tune,
    val scenes: Scenes,
)

internal class Scenes(
    val opens: List<Passenger.Ours>,
    val closes: List<Passenger.Ours>,
    val made: String,
    val guests: List<String>,
)

internal val Chapter.look: ChapterLook
    get() = when (this) {
        Chapter.BIRTHDAY -> birthday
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
)
