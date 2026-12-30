package com.dewijones92.totum.ui.kids

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.kids.Chapter
import com.dewijones92.totum.kids.Clip
import com.dewijones92.totum.kids.Game
import com.dewijones92.totum.kids.InPlace
import com.dewijones92.totum.kids.KidsCorner
import com.dewijones92.totum.kids.KidsSettings
import com.dewijones92.totum.kids.KidsVoice
import com.dewijones92.totum.kids.Language
import com.dewijones92.totum.kids.Lesson
import com.dewijones92.totum.kids.Luggage
import com.dewijones92.totum.kids.Noise
import com.dewijones92.totum.kids.Passenger
import com.dewijones92.totum.kids.Progress
import com.dewijones92.totum.kids.Ride
import com.dewijones92.totum.kids.Step
import com.dewijones92.totum.kids.Stop
import com.dewijones92.totum.kids.Tune
import com.dewijones92.totum.kids.Voyage
import com.dewijones92.totum.kids.Word
import com.dewijones92.totum.kids.WordId
import com.dewijones92.totum.kids.Words
import com.dewijones92.totum.kids.during
import com.dewijones92.totum.kids.entering
import com.dewijones92.totum.kids.finished
import com.dewijones92.totum.kids.mango.Happening
import com.dewijones92.totum.kids.mango.Treasure
import com.dewijones92.totum.kids.settles
import com.dewijones92.totum.kids.sizeIn

internal class Grows(
    val progress: () -> Progress = { Progress() },
    private val languages: Set<Language> = emptySet(),
    private val change: ((Progress) -> Progress) -> Unit = {},
) {
    fun enter(stop: Stop): Step {
        change { it.entering(stop, languages) }
        return progress().sizeIn(stop, languages)
    }

    fun during(stop: Stop, what: InPlace) = change { it.during(stop, what, languages) }

    fun finish(stop: Stop) = change { it.finished(stop, languages) }
}

@Suppress("TooManyFunctions")
internal class Travels(
    first: Voyage,
    settings: KidsSettings,
    everything: KidsVoice,
    recorded: Set<Clip>,
    private val grows: Grows = Grows(),
    private val keep: (Voyage) -> Unit,
) {
    val voice: KidsVoice = OnlyWhatSounds(everything) { settings.sounds(it, recorded) }
    var voyage by mutableStateOf(first)
        private set
    var stop: Stop? by mutableStateOf(null)
        private set
    var ride: Ride? by mutableStateOf(null)
        private set
    var roads: (Voyage) -> Ride? = { Ride.of(it) }
    private var chosen: Language? = null
    private var made: Luggage? = null
    var at: Stop? by mutableStateOf(first.train.previous)
        private set
    var size: Step = Step.FIRST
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

    val busy: Boolean get() = stop != null || ride != null || aside != null

    val tune: Tune?
        get() {
            val beside = aside
            val at = stop
            val on = ride
            return when {
                beside is Aside.Story -> beside.chapter.look.tune
                dances -> Tune.PARTY
                on != null -> on.to.chapter.look.tune
                at == null -> Tune.MAP
                at.look.makesItsOwnMusic -> null
                else -> at.chapter.look.tune
            }
        }

    val others: List<Language> get() = spoken.filter { it > language } + spoken.filter { it < language }

    fun step(game: Game): Step = grows.progress().step(game, language)

    fun happens(what: InPlace) {
        val at = stop ?: return
        if (aside == null) grows.during(at, what)
    }

    fun turnTo(chapter: Chapter) {
        Diag.log(KidsCorner.TAG, "the map turns to ${chapter.name.lowercase()}")
        at = null
        world = chapter
    }

    fun clip(word: String): Clip = (words[WordId(word)] ?: Words[WordId(word)]).clip(language)

    fun tell(spoken: List<String>, after: ShortArray?) {
        asked = listOfNotNull(spoken.lastOrNull())
        voice.say(spoken.map(::clip), after)
    }

    fun setOff(chosen: Language?) {
        val road = roads(voyage) ?: return arrive(voyage.train, chosen)
        this.chosen = chosen
        language = chosen ?: others.firstOrNull() ?: language
        asked = emptyList()
        voyage = voyage.setsOff().also(::stores)
        val way = road.meets.joinToString { it.what.name.lowercase() }
        Diag.log(KidsCorner.TAG, "the train sets off for ${road.to.name.lowercase()} in ${language.englishName}: $way")
        ride = road
    }

    fun arrive(at: Stop, chosen: Language?) {
        if (ride == null) this.chosen = chosen
        ride = null
        language = chosen ?: others.firstOrNull() ?: language
        Diag.log(KidsCorner.TAG, "the journey stops at ${at.name.lowercase()} in ${language.englishName}")
        asked = emptyList()
        this.at = at
        size = grows.enter(at)
        stop = at
        if (voyage.beginsAt(at)) lay(Aside.Opens(at.chapter))
    }

    fun changes(to: (Voyage) -> Voyage) {
        voyage = to(voyage).also(::stores)
    }

    fun lay(over: Aside) {
        Diag.log(KidsCorner.TAG, "over the map: $over")
        aside = over
    }

    fun told(story: Aside.Story) {
        if (aside != story) return
        voice.stop()
        aside = null
        when (story) {
            is Aside.Opens -> voyage = voyage.toldOf(story.chapter).also(::stores)
            is Aside.Closes -> turnTo(voyage.train.chapter)
        }
    }

    fun play() {
        Diag.log(KidsCorner.TAG, "from the map to the four games")
        at = null
        playground = true
    }

    fun toTheMap() {
        made?.takeIf { stop != null }?.let { return finish(it) }
        voice.stop()
        stop = null
        ride = null
        playground = false
        aside = null
        if (lesson != null) {
            Diag.log(KidsCorner.TAG, "the lesson $lesson waits for the next visit")
            laterLessons = true
        }
    }

    fun turn(to: Language? = null) {
        language = to ?: others.firstOrNull() ?: return
        voice.say(asked.ifEmpty { listOf(Words.greeting.id.value) }.map(::clip))
    }

    fun keep(luggage: Luggage) {
        val at = stop ?: return
        voyage = voyage.keeping(at, luggage).also(::stores)
    }

    fun makes(luggage: Luggage) {
        val at = stop ?: return
        if (made != null) return
        made = luggage
        stores(voyage)
        grows.finish(at)
    }

    private fun stores(now: Voyage) {
        val at = stop
        val done = made
        keep(if (at == null || done == null) now else now.finished(at, done))
    }

    fun finish(luggage: Luggage, drivesOn: Boolean = false) {
        val at = stop ?: return
        val isNext = at == voyage.train
        val closes = isNext && at.endsItsChapter
        val was = voyage.coloured(at.chapter)
        voyage = voyage.finished(at, luggage).also(keep)
        if (made == null) grows.finish(at)
        made = null
        Diag.log(KidsCorner.TAG, "done at ${at.name.lowercase()}; the train is at ${voyage.train.name.lowercase()} now")
        stop = null
        tells(Happening.StopDone)
        when {
            closes -> lay(Aside.Closes(at.chapter, was))
            drivesOn && isNext && roads(voyage) != null -> setOff(chosen)
        }
    }
}

internal fun Travels.learnt(lesson: Lesson) {
    changes { it.learnt(lesson) }
    Diag.log(KidsCorner.TAG, "the lesson ${lesson.name.lowercase()} is over; next is ${voyage.lesson}")
}

internal fun Travels.dress(treasure: Treasure) {
    changes { it.copy(wardrobe = it.wardrobe.touched(treasure)) }
    tells(if (voyage.wardrobe.wears(treasure)) Happening.Right else Happening.SomethingElse)
}

internal fun Travels.composed(melody: List<Int>) {
    changes { it.copy(melody = melody) }
    Diag.log(KidsCorner.TAG, "an own tune of ${melody.size} notes is kept")
}

internal fun Travels.say(spoken: List<String>, after: Noise? = null) = tell(spoken, after?.sound)

internal fun Travels.say(word: String, after: Noise? = null) = say(listOf(word), after)

internal fun Travels.count(number: Int, after: Noise? = null) = say(Words.numbers[number - 1].id.value, after)

internal fun Travels.plays(sound: ShortArray) = voice.say(emptyList(), after = sound)

internal suspend fun Travels.settles(atLeastMs: Long = 0) = voice.settles(atLeastMs)

internal fun Travels.sounds(noise: Noise) = voice.squeak(noise.sound)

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
