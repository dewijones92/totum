package com.dewijones92.totum.kids

import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.kidlock.KidLock
import com.dewijones92.totum.kidlock.LockedOver
import com.dewijones92.totum.kids.mango.Wardrobe
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.ui.kids.KidsPictures
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class KidsCornerTest {
    private val lock = KidLock()
    private val store = InMemoryKidsStore()
    private var quietened = 0
    private val corner = KidsCorner(store, lock, SilentKidsVoice()) { quietened++ }

    private fun playing(wantsToPlay: Boolean = true) = FakePlaybackController().apply {
        emitState(
            PlaybackState(
                itemId = MediaItemId("ep1"),
                title = "Episode",
                artist = null,
                artworkUrl = null,
                isPlaying = wantsToPlay,
                positionMs = 5_000,
                durationMs = 600_000,
                speed = 1.5f,
                wantsToPlay = wantsToPlay,
            ),
        )
    }

    @Test
    fun `starting quietens this phone and locks it to the games`() {
        corner.start("test")
        assertEquals(1, quietened)
        assertTrue(lock.locked.value)
        assertEquals(LockedOver.GAMES, lock.over.value)
    }

    @Test
    fun `the games change none of the ways something plays, on a speaker or here`() {
        corner.start("test")
        assertFalse("the lock over a video does, the games do not", lock.playsForKids.value)
        assertTrue("reminders still hold back", lock.modeOn.value)
        lock.unlock("test")
        lock.lock("the player")
        assertEquals(LockedOver.VIDEO, lock.over.value)
        assertTrue(lock.playsForKids.value)
    }

    @Test
    fun `with nothing left to play it neither locks nor pauses`() {
        corner.change("test") { it.copy(languages = emptySet()) }
        corner.start("test")
        assertFalse(lock.locked.value)
        assertEquals(0, quietened)
    }

    @Test
    fun `a choice is kept`() {
        corner.change("test") { it.with(Language.ENGLISH, on = false) }
        assertFalse(Language.ENGLISH in KidsCorner(store, lock, SilentKidsVoice()).settings.value.languages)
    }

    @Test
    fun `what plays here is paused where it was, and nothing starts it again`() {
        val controller = playing()
        quietenThisPhone(controller) { null }
        lock.lock("test", LockedOver.GAMES)
        lock.unlock("test")
        assertFalse(controller.state.value!!.wantsToPlay)
        assertEquals(5_000L, controller.state.value!!.positionMs)
        assertEquals(1.5f, controller.state.value!!.speed)
    }

    @Test
    fun `what plays on a TV or speaker is left alone`() {
        val controller = playing()
        quietenThisPhone(controller) { "a TV" }
        assertTrue(controller.state.value!!.wantsToPlay)
    }

    @Test
    fun `something already paused is left as it is`() {
        val controller = playing(wantsToPlay = false)
        quietenThisPhone(controller) { null }
        assertFalse(controller.state.value!!.wantsToPlay)
    }

    @Test
    fun `every clip listed is in the app, and every clip in the app is listed`() {
        val folder = listOf(File("src/main/assets"), File("app/src/main/assets")).first(File::isDirectory)
        val there = File(folder, Clip.FOLDER).walkTopDown().filter(File::isFile)
            .map { it.relativeTo(folder).invariantSeparatorsPath }.toSet()
        assertEquals(Clips.all.map(Clip::asset).toSet(), there)
        assertTrue(there.all { File(folder, it).length() > SMALLEST_CLIP_BYTES })
    }

    @Test
    fun `nothing in the corner reaches the network or a link, or opens a microphone itself`() {
        val root = listOf(File(".."), File(".")).first { File(it, "lib/kids").isDirectory }
        val code = listOf("lib/kids/src/main", "$APP/kids", "$APP/ui/kids")
            .flatMap { File(root, it).walkTopDown().filter { file -> file.extension == "kt" } }
        assertTrue(code.size > FEWEST_FILES)
        val ways = listOf(
            "java.net", "okhttp", "ktor", "ACTION_VIEW", "LocalUriHandler", "WebView", "startActivity",
            "AudioRecord", "MediaRecorder", "StatEvent",
        )
        assertEquals(emptyList<String>(), code.filter { file -> ways.any { it in file.readText() } }.map(File::getPath))
    }

    @Test
    fun `the games do not know the recorder`() {
        val root = listOf(File(".."), File(".")).first { File(it, "lib/kids").isDirectory }
        val code = listOf("lib/kids/src/main", "$APP/kids", "$APP/ui/kids")
            .flatMap { File(root, it).walkTopDown().filter { file -> file.extension == "kt" } }
        val naming = code.filter { "totum.ownvoice" in it.readText() }.map(File::getName).sorted()
        assertEquals("only the grown-up's page has the recorder", listOf("Recorder.kt", "VoiceCheck.kt"), naming)
        val using = code.filter { "rememberRecorder(" in it.readText() }.map(File::getName).sorted()
        assertEquals(listOf("KidsCornerScreen.kt", "Recorder.kt"), using)
    }

    @Test
    fun `the voices know no speaker or TV`() {
        val root = listOf(File(".."), File(".")).first { File(it, "lib/kids").isDirectory }
        val voices = listOf("KidsVoice.kt", "VoiceOfTheGames.kt", "OwnSounds.kt").map { File(root, "$APP/kids/$it") }
        val elsewhere = listOf("CastTarget", "PlaybackController", "PlaybackQueue", "TargetPlayer")
        val knowing = voices.filter { file -> elsewhere.any { it in file.readText() } }
        assertEquals(emptyList<File>(), knowing)
    }

    @Test
    fun `while it is locked the page plays nothing`() {
        val voice = SilentKidsVoice()
        val dog = Clip(WordId("dog"), Language.WELSH)
        val page = KidsCorner(store, lock, voice)
        page.hear(dog)
        lock.lock("test")
        page.hear(dog)
        assertEquals(listOf(listOf(dog)), voice.said)
    }

    @Test
    fun `a report has the number of recordings, and the choices for a backup have not even that`() {
        val own = object : OwnSounds {
            override val kept = MutableStateFlow(setOf(Clip(WordId("dog"), Language.WELSH)))
            override fun soundOf(clip: Clip): File? = null
        }
        val with = KidsCorner(store, lock, SilentKidsVoice(), own)
        assertEquals("1", with.diagnostics.getValue("kidsCorner.ownRecordings"))
        assertFalse("dog" in with.diagnostics.toString())
        assertEquals(KidsSettings.encode(corner.settings.value), KidsSettings.encode(with.settings.value))
    }

    @Test
    fun `a report says whether words are shown and how Mandarin is read`() {
        assertEquals("pinyin", corner.diagnostics.getValue("kidsCorner.written"))
        corner.change("test") { it.copy(reading = Reading.ZHUYIN) }
        assertEquals("zhuyin", corner.diagnostics.getValue("kidsCorner.written"))
        corner.change("test") { it.copy(written = false) }
        assertEquals("off", corner.diagnostics.getValue("kidsCorner.written"))
    }

    @Test
    fun `the name of the driver is in no report, no backup and no log`() {
        val before = Breadcrumbs.snapshot().size
        corner.driver.change { it.named("Pippin").drawnAs("🐶") }
        assertEquals("animal", corner.diagnostics.getValue("kidsCorner.driver"))
        assertFalse("Pippin" in corner.diagnostics.toString())
        assertFalse("Pippin" in KidsSettings.encode(corner.settings.value))
        val lines = Breadcrumbs.snapshot().map { it.message }
        assertTrue("it says that there is a name", lines.size > before && lines.any { "named=true" in it })
        assertFalse("Pippin" in lines.toString())
    }

    @Test
    fun `the hello is said as the games open, and nothing without one`() {
        val voice = SilentKidsVoice()
        KidsCorner(store, lock, voice).sayHello()
        assertEquals(emptyList<List<Clip>>(), voice.said)
        val own = object : OwnSounds {
            override val kept = MutableStateFlow(setOf(Driver.HELLO))
            override fun soundOf(clip: Clip): File? = null
        }
        KidsCorner(store, lock, voice, own).sayHello()
        assertEquals(listOf(listOf(Driver.HELLO)), voice.said)
    }

    @Test
    fun `every animal that can drive has a picture in the app`() {
        val folder = listOf(File("src/main/assets"), File("app/src/main/assets")).first(File::isDirectory)
        assertEquals(emptyList<String>(), Driver.ANIMALS.filterNot { File(folder, KidsPictures.fileOf(it)).exists() })
    }

    private inner class WatchedStore(val kept: Voyage, val meanwhile: () -> Unit = {}) : KidsStore by store {
        val readOn = mutableListOf<Thread>()
        var askedHowItGoes = 0
            private set

        override fun voyage(): Voyage {
            readOn += Thread.currentThread()
            meanwhile()
            return kept
        }

        override fun howItGoes(): HowItGoes {
            askedHowItGoes++
            return store.howItGoes()
        }
    }

    private val capped = Voyage(wardrobe = Wardrobe().after(Stop.PATCH))
    private val hatted = capped.copy(wardrobe = capped.wardrobe.after(Stop.BAKERY))

    @Test
    fun `the journey is read when somebody asks, away from the thread that draws, and then follows the games`() =
        runTest {
            val kept = WatchedStore(capped)
            val page = KidsCorner(kept, lock, SilentKidsVoice())
            assertNull(page.journey.value)
            assertEquals("it was read before anybody asked", 0, kept.readOn.size)
            assertEquals("how it goes was read before anybody asked", 0, kept.askedHowItGoes)
            repeat(2) { page.readTheJourney() }
            assertEquals(capped, page.journey.value)
            assertNotEquals(Thread.currentThread(), kept.readOn.single())
            page.keep(hatted)
            assertEquals(hatted, page.journey.value)
        }

    @Test
    fun `what the games keep while an older journey is being read is not overwritten by it`() = runTest {
        lateinit var page: KidsCorner
        page = KidsCorner(WatchedStore(capped) { page.keep(hatted) }, lock, SilentKidsVoice())
        page.readTheJourney()
        assertEquals(hatted, page.journey.value)
    }

    private companion object {
        const val HOUR_MS = 3_600_000L
        const val APP = "app/src/main/java/com/dewijones92/totum"
        const val SMALLEST_CLIP_BYTES = 500
        const val FEWEST_FILES = 8
    }

    @Test
    fun `what a child has learnt outlives the app, and starting everything again leaves the settings`() {
        val page = KidsCorner(store, lock, SilentKidsVoice())
        page.change("test") { it.with(Language.ENGLISH, on = false) }
        page.keep(Voyage(train = Stop.BAKERY))
        val find = Skill.of(Game.FIND, Language.WELSH)
        page.byHand("test") { it.set(find, Step.THIRD) }
        val opened = KidsCorner(store, lock, SilentKidsVoice())
        assertEquals(Step.THIRD, opened.progress.value.level(find).step)
        opened.startAgain(StartAgain.OfGame(Game.FIND)).also { undo ->
            assertEquals(Step.FIRST, opened.progress.value.level(find).step)
            assertEquals("the journey goes on", Stop.BAKERY, store.voyage().train)
            undo()
        }
        assertEquals("Undo has it", Step.THIRD, store.howItGoes().of().level(find).step)
        opened.startAgain(StartAgain.OfEverything)
        assertEquals(Progress(), store.howItGoes().of())
        assertEquals(Voyage(), store.voyage())
        assertFalse(Language.ENGLISH in opened.settings.value.languages)
    }

    @Test
    fun `nothing of how it goes is in a report or the log`() {
        val find = Skill.of(Game.FIND, Language.WELSH)
        val about = corner.diagnostics
        val round = ListenRound(Language.WELSH, emptyList())
        val heard = Effort(heard = setOf(Clip(WordId("dog"), Language.WELSH)))
        corner.byHand("a level") { it.set(find, Step.THIRD).played(round, heard, 1) }
        assertEquals(about, corner.diagnostics)
        assertFalse(Breadcrumbs.snapshot().any { "find/cy" in it.message || "THIRD" in it.message })
    }

    @Test
    fun `a size of the story outlives the app, and the log says neither which nor which way`() {
        val about = corner.diagnostics
        val one = setOf(Language.ENGLISH)
        fun plays(vararg what: InPlace): List<String> {
            corner.byHand("test") { it.resize(Movement.DRAG, Step.THIRD, one) }
            Breadcrumbs.clear()
            repeat(2) {
                corner.follows { it.entering(Stop.TOWER, one) }
                what.forEach { how -> corner.follows { it.during(Stop.TOWER, how, one) } }
                corner.follows { it.finished(Stop.TOWER, one) }
            }
            return Breadcrumbs.snapshot().filter { it.tag == KidsCorner.TAG }.map { it.message }.distinct()
        }
        fun opened() = KidsCorner(store, lock, SilentKidsVoice()).progress.value.size(Movement.DRAG, one).step
        val up = plays(InPlace.TOUCH)
        assertEquals(Step.FOURTH, opened())
        val down = plays(InPlace.TOUCH, InPlace.HELP)
        assertEquals(Step.FIRST, opened())
        assertEquals(listOf("a size moved by itself"), up)
        assertEquals(up, down)
        assertEquals(about, corner.diagnostics)
    }

    @Test
    fun `the first time alone moves nothing where the games stand higher, and the log says nothing`() {
        val every = Language.entries.toSet()
        corner.byHand("test") { goes ->
            every.fold(goes) { so, language -> so.set(Skill.of(Game.FIND, language), Step.THIRD) }
        }
        fun log() = Breadcrumbs.snapshot().count { it.message == "a size moved by itself" }
        fun plays(what: InPlace) {
            corner.follows { it.entering(Stop.TOWER, every) }
            listOf(InPlace.TOUCH, what).forEach { how -> corner.follows { it.during(Stop.TOWER, how, every) } }
            corner.follows { it.finished(Stop.TOWER, every) }
        }
        Breadcrumbs.clear()
        plays(InPlace.TOUCH)
        assertEquals(Size(Step.THIRD, alone = 1), corner.progress.value.sizes[Movement.DRAG])
        assertEquals("nothing moved", 0, log())
        plays(InPlace.HELP)
        assertEquals(Step.SECOND, corner.progress.value.sizes[Movement.DRAG]?.step)
        assertEquals("it moved", 1, log())
    }

    @Test
    fun `a visit is over after the minutes that were chosen, and starting again begins a new one`() {
        var now = 0L
        val page = KidsCorner(store, lock, SilentKidsVoice(), now = { now })
        page.start("test")
        now = 24 * HOUR_MS
        assertNull("no limit until one is chosen", page.visitEndsInMs())
        page.change("test") { it.copy(visit = VisitLength.SHORT) }
        assertEquals("it is over", 0L, page.visitEndsInMs())
        lock.unlock("test")
        page.start("test")
        assertEquals(HOUR_MS / 6, page.visitEndsInMs())
        now += HOUR_MS / 6 - 1
        assertEquals(1L, page.visitEndsInMs())
        now += 2
        assertEquals("it stays over", 0L, page.visitEndsInMs())
    }

    @Test
    fun `with the music off no tune is asked for`() {
        val asked = mutableListOf<Tune>()
        val music = object : KidsMusic by NoKidsMusic {
            override fun play(tune: Tune) {
                asked += tune
            }
        }
        val page = KidsCorner(store, lock, SilentKidsVoice(), music = music)
        page.hears(Tune.MAP)
        page.change("test") { it.copy(music = false) }
        page.hears(Tune.PARTY)
        assertEquals(listOf(Tune.MAP), asked)
    }

    @Test
    fun `what a child knows how to do is kept, and is in no report and no log`() {
        val about = corner.diagnostics
        Breadcrumbs.clear()
        repeat(Guide.KNOWN) { corner.did(Act.STIR) }
        val opened = KidsCorner(store, lock, SilentKidsVoice())
        assertEquals(Guide.KNOWN, opened.progress.value.times(Act.STIR))
        assertEquals(0, opened.progress.value.times(Act.EGGS))
        assertEquals(about, corner.diagnostics)
        assertFalse(Breadcrumbs.snapshot().any { "stir" in it.message.lowercase() })
    }

    @Test
    fun `a grown-up opens any place, and the page and the games both see it`() {
        corner.changeTheJourney("test") { it.openedAt(Stop.PARTY) }
        assertEquals(Stop.PARTY, corner.voyage().train)
        assertEquals(Stop.PARTY, corner.journey.value?.train)
        assertNull("the first steps would still come before it", corner.voyage().lesson)
    }
}
