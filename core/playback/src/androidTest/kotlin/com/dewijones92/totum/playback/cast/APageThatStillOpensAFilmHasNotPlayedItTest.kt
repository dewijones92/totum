package com.dewijones92.totum.playback.cast

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.playback.cast.control.PageFailure
import com.dewijones92.totum.playback.cast.tv.eventually
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList

/** A page reports every second, also while its player still opens the film (#223, review round 1). */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class APageThatStillOpensAFilmHasNotPlayedItTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val link = ScreenLink(key = null, page = { ByteArray(0) })
    private val asked = CopyOnWriteArrayList<String>()
    private val looked = CopyOnWriteArrayList<String>()

    @Volatile private var loads = 0L
    private lateinit var screen: ScreenPlayer

    @Before
    fun open() = onMain {
        screen = ScreenPlayer(link, urlFor = {
            loads++
            RoutedStream("http://phone.example/manifest.mpd", direct = false)
        })
        screen.screenId = PAGE
        screen.follow()
        val watch = CastStepDownWatch(
            screen,
            stepDownFor = { null },
            anotherWay = { id, then ->
                asked += id
                then("the film without its picture")
            },
            lookAtTheSource = { id, _ -> looked += id },
        )
        screen.addListener(watch)
        screen.onRefused = watch::refused
        screen.onBroke = watch::broke
        screen.setMediaItem(MediaItem.Builder().setMediaId("film").build(), STARTS_AT_MS)
        screen.playWhenReady = true
        screen.prepare()
    }

    @After
    fun close() = onMain { screen.release() }

    @Test
    fun aRefusalAfterAnOlderPageSaidThatItWaitsForNothingSendsTheNextWay() {
        val first = loads
        says(positionMs = 0)
        eventually("the player calls that ready") { onMain { screen.playbackState } == Player.STATE_READY }

        says(positionMs = 0, error = REFUSED)

        eventually("the next way is asked for") { asked == listOf("film") }
        eventually("and sent") { loads > first }
        assertEquals("from its place", STARTS_AT_MS, onMain { screen.currentPosition })
    }

    @Test
    fun aRefusalWhileThePageSaysThatItStillOpensItSendsTheNextWay() {
        says(positionMs = STARTS_AT_MS, playing = true, buffering = true)
        settle()
        assertNotEquals(Player.STATE_READY, onMain { screen.playbackState })

        says(positionMs = STARTS_AT_MS, error = REFUSED)

        eventually("the next way is asked for") { asked == listOf("film") }
    }

    @Test
    fun anErrorAfterItHasPlayedIsLookedForAtTheSource() {
        says(positionMs = STARTS_AT_MS, playing = true)
        settle()
        says(positionMs = STARTS_AT_MS + 3_000, playing = true)
        settle()

        says(positionMs = STARTS_AT_MS + 4_000, error = REFUSED)

        eventually("the source is looked at") { looked == listOf("film") }
        assertEquals(emptyList<String>(), asked)
    }

    private fun says(positionMs: Long, playing: Boolean = false, buffering: Boolean = false, error: String? = null) {
        val now = System.currentTimeMillis()
        link.onReport(PAGE, ScreenReport(positionMs, playing, buffering, ended = false, error, now, load = loads))
    }

    private fun settle() = instrumentation.waitForIdleSync()

    private fun <T> onMain(ask: () -> T): T {
        var answer: Result<T>? = null
        instrumentation.runOnMainSync { answer = runCatching(ask) }
        return answer!!.getOrThrow()
    }

    private companion object {
        const val PAGE = "pc-test"
        const val STARTS_AT_MS = 42_000L
        val REFUSED = PageFailure(PageFailure.Kind.FORMAT, "code 4032").onTheWire()
    }
}
