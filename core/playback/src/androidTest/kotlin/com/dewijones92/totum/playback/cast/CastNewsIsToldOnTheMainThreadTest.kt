package com.dewijones92.totum.playback.cast

import android.os.Looper
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dewijones92.totum.domain.VideoCodecFamily
import com.dewijones92.totum.playback.CastCodecStep
import com.dewijones92.totum.playback.CastProblem
import com.dewijones92.totum.playback.CastStage
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** The cast server, a speaker and a PC screen speak from their own threads; a session answers only on its player's. */
@RunWith(AndroidJUnit4::class)
class CastNewsIsToldOnTheMainThreadTest {

    private val toldOn = LinkedBlockingQueue<Looper>()
    private val status = CastStatus { toldOn.add(Looper.myLooper() ?: error("told on a thread with no looper")) }

    @Test
    fun everyKindOfNewsFromAnotherThreadIsToldOnTheMainOne() {
        val step = CastCodecStep(VideoCodecFamily.entries.first(), null)
        val news = mapOf<String, () -> Unit>(
            "videos" to { status.videos(mapOf("a" to "refused"), emptyMap(), emptyMap(), emptyMap()) },
            "codecSteps" to { status.codecSteps(mapOf("a" to step)) },
            "problem" to { status.problem(CastProblem.NO_ADDRESS) },
            "failed" to { status.failed("a", "the speaker refused it") },
            "stage" to { status.stage("a", CastStage.PREPARING, null) },
            "screens" to { status.screens(emptyList()) },
            "screenPage" to { status.screenPage("http://192.0.2.1/") },
            "nearby" to { status.nearby("Kitchen") },
            "nearbyVolume" to { status.nearbyVolume(5) },
            "nearbyProblem" to { status.nearbyProblem("the speaker went away") },
        )
        news.forEach { (what, say) ->
            var refused: Throwable? = null
            Thread { refused = runCatching(say).exceptionOrNull() }.apply { start() }.join()
            assertEquals("$what threw on its own thread", null, refused)
            assertEquals("$what was told on", Looper.getMainLooper(), toldOn.poll(WAIT_S, TimeUnit.SECONDS))
        }
    }

    private companion object {
        const val WAIT_S = 10L
    }
}
