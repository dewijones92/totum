package com.dewijones92.totum.kids

import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.kidlock.KidLock
import com.dewijones92.totum.kidlock.LockedOver
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.fake.FakePlaybackController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun `nothing in the corner can reach the network, a link or a microphone`() {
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

    private companion object {
        const val APP = "app/src/main/java/com/dewijones92/totum"
        const val SMALLEST_CLIP_BYTES = 500
        const val FEWEST_FILES = 8
    }
}
