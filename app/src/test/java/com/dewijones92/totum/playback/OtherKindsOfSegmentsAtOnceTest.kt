package com.dewijones92.totum.playback

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SkipCategory
import com.dewijones92.totum.domain.SkipSegment
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.playback.fake.FakePlaybackController
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class OtherKindsOfSegmentsAtOnceTest {

    private val sponsor = SkipSegment(10.seconds, 20.seconds, SkipCategory.SPONSOR)
    private val intro = SkipSegment(0.seconds, 5.seconds, SkipCategory.INTRO)
    private val both = setOf(SkipCategory.SPONSOR, SkipCategory.INTRO)

    private val kinds = MutableStateFlow(setOf(SkipCategory.SPONSOR))
    private val nowPlaying = MutableStateFlow<PlayableItem?>(null)
    private val controller = FakePlaybackController()
    private val asked = mutableListOf<String>()
    private var answer = CompletableDeferred<List<SkipSegment>?>()

    private val skipped get() = controller.state.value?.skipSegments

    private fun TestScope.watch() {
        val watcher = OtherKindsOfSegmentsAtOnce(kinds, nowPlaying, controller) { item ->
            asked += item.item.id.value
            answer.await()
        }
        backgroundScope.launch { watcher.watch() }
        runCurrent()
    }

    private fun play(id: String, segments: List<SkipSegment>) {
        val item = MediaItem(MediaItemId(id), SourceId("made-up"), "A talk", publishedAt = null, duration = null)
        val url = HttpUrl.of("https://example.com/$id")
        nowPlaying.value = PlayableItem(item, PlayHandle.Video(url))
        controller.play(item, MediaKind.VIDEO, skipSegments = segments, subtitles = emptyList())
    }

    @Test
    fun `a kind that is added is looked up at once for what plays`() = runTest {
        play("talk", listOf(sponsor))
        watch()
        assertEquals("nothing was changed", emptyList<String>(), asked)

        kinds.value = both
        runCurrent()
        assertEquals(listOf("talk"), asked)
        assertEquals("until the answer is there", listOf(sponsor), skipped)

        answer.complete(listOf(intro, sponsor))
        runCurrent()
        assertEquals(listOf(intro, sponsor), skipped)
    }

    @Test
    fun `a kind that is taken away is not skipped any more, also when nobody answers`() = runTest {
        play("talk", listOf(intro, sponsor))
        watch()

        kinds.value = setOf(SkipCategory.INTRO)
        runCurrent()
        assertEquals("before the answer", listOf(intro), skipped)

        answer.complete(null)
        runCurrent()
        assertEquals(listOf(intro), skipped)
    }

    @Test
    fun `what was got ready before the change is looked up when it starts`() = runTest {
        play("talk", listOf(sponsor))
        watch()
        answer.complete(listOf(intro, sponsor))
        kinds.value = both
        runCurrent()

        play("next-talk", listOf(sponsor))
        runCurrent()

        assertEquals(listOf("talk", "next-talk"), asked)
        assertEquals(listOf(intro, sponsor), skipped)
    }

    @Test
    fun `an answer that comes after the next change is not used`() = runTest {
        play("talk", listOf(sponsor))
        watch()
        val late = answer
        kinds.value = both
        runCurrent()

        answer = CompletableDeferred()
        kinds.value = emptySet()
        runCurrent()
        late.complete(listOf(intro, sponsor))
        runCurrent()

        assertEquals(emptyList<SkipSegment>(), skipped)
    }
}
