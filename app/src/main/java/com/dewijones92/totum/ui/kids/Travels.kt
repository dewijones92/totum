package com.dewijones92.totum.ui.kids

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.kids.Chapter
import com.dewijones92.totum.kids.Clip
import com.dewijones92.totum.kids.Game
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.kids.KidsSettings
import com.dewijones92.totum.kids.KidsVoice
import com.dewijones92.totum.kids.Language
import com.dewijones92.totum.kids.Lesson
import com.dewijones92.totum.kids.Luggage
import com.dewijones92.totum.kids.Noise
import com.dewijones92.totum.kids.Passenger
import com.dewijones92.totum.kids.Progress
import com.dewijones92.totum.kids.Step
import com.dewijones92.totum.kids.Stop
import com.dewijones92.totum.kids.Tune
import com.dewijones92.totum.kids.Voyage
import com.dewijones92.totum.kids.Word
import com.dewijones92.totum.kids.WordId
import com.dewijones92.totum.kids.Words
import com.dewijones92.totum.kids.mango.Happening
import com.dewijones92.totum.kids.mango.Treasure

internal class Travels(
    first: Voyage,
    settings: KidsSettings,
    everything: KidsVoice,
    recorded: Set<Clip>,
    private val progress: () -> Progress = { Progress() },
    private val keep: (Voyage) -> Unit,
) {
    val voice: KidsVoice = OnlyWhatSounds(everything) { settings.sounds(it, recorded) }
    var voyage by mutableStateOf(first)
        private set
    var stop: Stop? by mutableStateOf(null)
        private set
    var at: Stop? by mutableStateOf(first.train.previous)
        private set
    var world: Chapter by mutableStateOf(first.train.chapter)
        private set
    var playground by mutableStateOf(false)
        private set
    var language by mutableStateOf(settings.languages.minOrNull() ?: Language.ENGLISH)
        private set
    private val words = settings.words.associateBy(Word::id)
    private val spoken = settings.languages.sorted()
    private var asked: List<String> = emptyList()
    var tells: (Happening) -> Unit = {}
    var aside: Aside? by mutableStateOf(null)
        private set
    var dances by mutableStateOf(false)
    private var laterLessons by mutableStateOf(false)
    val lesson: Lesson? get() = voyage.lesson.takeUnless { laterLessons }

    val busy: Boolean get() = stop != null || aside != null

    val tune: Tune
        get() = when (val beside = aside) {
            is Aside.Story -> beside.chapter.look.tune
            else -> if (dances) Tune.PARTY else stop?.chapter?.look?.tune ?: Tune.MAP
        }

    val others: List<Language> get() = spoken.filter { it > language } + spoken.filter { it < language }

    fun step(game: Game): Step = progress().step(game, language)

    fun turnTo(chapter: Chapter) {
        Diag.log(KidsCorner.TAG, "the map turns to ${chapter.name.lowercase()}")
        at = null
        world = chapter
    }

    fun clip(word: String): Clip = (words[WordId(word)] ?: Words[WordId(word)]).clip(language)

    fun say(word: String, after: Noise? = null) = say(listOf(word), after)

    fun say(spoken: List<String>, after: Noise? = null) {
        asked = listOfNotNull(spoken.lastOrNull())
        voice.say(spoken.map(::clip), after?.sound)
    }

    fun count(number: Int, after: Noise? = null) = say(Words.numbers[number - 1].id.value, after)

    fun sounds(noise: Noise) = voice.squeak(noise.sound)

    fun arrive(at: Stop, chosen: Language?) {
        language = chosen ?: others.firstOrNull() ?: language
        Diag.log(KidsCorner.TAG, "the journey stops at ${at.name.lowercase()} in ${language.englishName}")
        asked = emptyList()
        this.at = at
        stop = at
        if (voyage.beginsAt(at)) tell(Aside.Opens(at.chapter))
    }

    fun learnt(lesson: Lesson) {
        voyage = voyage.learnt(lesson).also(keep)
        Diag.log(KidsCorner.TAG, "the lesson ${lesson.name.lowercase()} is over; next is ${voyage.lesson}")
    }

    private fun tell(story: Aside.Story) {
        Diag.log(KidsCorner.TAG, "a scene is told: $story")
        aside = story
    }

    fun told(story: Aside.Story) {
        if (aside != story) return
        voice.stop()
        aside = null
        when (story) {
            is Aside.Opens -> voyage = voyage.toldOf(story.chapter).also(keep)
            is Aside.Closes -> turnTo(voyage.train.chapter)
        }
    }

    fun play() {
        Diag.log(KidsCorner.TAG, "from the map to the four games")
        at = null
        playground = true
    }

    fun toTheMap() {
        voice.stop()
        stop = null
        playground = false
        aside = null
        if (lesson != null) {
            Diag.log(KidsCorner.TAG, "the lesson $lesson waits for the next visit")
            laterLessons = true
        }
    }

    fun toTheBox() {
        Diag.log(KidsCorner.TAG, "the dressing-up box is open; ${voyage.wardrobe.box.size} things in it")
        aside = Aside.Dressing
    }

    fun toTheAlbum() {
        Diag.log(KidsCorner.TAG, "the album is open")
        aside = Aside.Album
    }

    fun dress(treasure: Treasure) {
        voyage = voyage.copy(wardrobe = voyage.wardrobe.touched(treasure)).also(keep)
        tells(if (voyage.wardrobe.wears(treasure)) Happening.Right else Happening.SomethingElse)
    }

    fun turn(to: Language? = null) {
        language = to ?: others.firstOrNull() ?: return
        voice.say(asked.ifEmpty { listOf(Words.greeting.id.value) }.map(::clip))
    }

    fun keep(luggage: Luggage) {
        val at = stop ?: return
        voyage = voyage.keeping(at, luggage).also(keep)
    }

    fun finish(luggage: Luggage) {
        val at = stop ?: return
        val closes = at == voyage.train && at.endsItsChapter
        voyage = voyage.finished(at, luggage).also(keep)
        Diag.log(KidsCorner.TAG, "done at ${at.name.lowercase()}; the train is at ${voyage.train.name.lowercase()} now")
        stop = null
        if (closes) tell(Aside.Closes(at.chapter))
        tells(Happening.StopDone)
    }
}

private class OnlyWhatSounds(private val voice: KidsVoice, private val sounds: (Clip) -> Boolean) : KidsVoice by voice {
    override fun say(clips: List<Clip>, after: ShortArray?) = voice.say(clips.filter(sounds), after)
}

internal val Passenger.drawn: String
    get() = when (this) {
        is Passenger.Ours -> drawn
        is Passenger.Own -> "🐶"
    }

internal val Passenger.word: String
    get() = when (this) {
        is Passenger.Ours -> word.value
        is Passenger.Own -> Words.greeting.id.value
    }
