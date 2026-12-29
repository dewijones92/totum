package com.dewijones92.totum.queue

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.LocalCopy
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.PlayedFrom
import com.dewijones92.totum.domain.RepeatMode
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.playback.PlaybackProblem
import com.dewijones92.totum.playback.PlaysOn
import com.dewijones92.totum.playback.StreamFailure.Reason
import com.dewijones92.totum.playback.TrackKind
import com.dewijones92.totum.ytdlp.MediaFormat
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** ADR 327: what a decoder here cannot show goes on with what is left of the same item, and then with the next one. */
@OptIn(ExperimentalCoroutinesApi::class)
class APictureThatFailsNeverStopsTheQueueTest : WithTheRealQueueAndRecovery() {

    @Before
    fun nothingIsKeptAtHome() {
        homeHeight = null
    }

    private fun withALadder(vararg pictures: MediaFormat, id: String = ID) {
        val sound = FakeYtDlpEngine.sampleMetadata(id).formats.filter { !it.hasVideo }
        engine.registerMedia(watch(id), FakeYtDlpEngine.sampleMetadata(id).copy(formats = pictures.toList() + sound))
    }

    private fun picture(height: Int, codec: String) = MediaFormat(
        formatId = "$height$codec",
        container = "mp4",
        width = height * 16 / 9,
        height = height,
        hasVideo = true,
        hasAudio = false,
        fileSizeBytes = null,
        url = pictureOf(height, codec),
        videoCodec = codec,
    )

    /** A film at an address of its own, as a torrent is: no ladder, and its sound in the same file. */
    private fun film(id: String, soundAlone: String? = null) = PlayableItem(
        item = MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("films"),
            title = "a film",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of(fileOf(id)),
        ),
        handle = PlayHandle.Podcast(audioUrl = soundAlone?.let(HttpUrl::of)),
    )

    private suspend fun TestScope.filmsPlaying(vararg ids: String): PlaybackQueue {
        val queue = queue()
        queue.playAll(ids.map { film(it) })
        assertEquals(fileOf(ids.first()), settled().first)
        return queue
    }

    private fun assertWithItsPicture(shown: Boolean) = assertEquals("picture off", !shown, controller.lastAudioOnly)

    private fun told() = refused.map { it.soundPlays }

    @Test
    fun `another codec comes first, then a lower picture, then the sound, all from the same place`() = runTest {
        withALadder(picture(1080, AVC), picture(1080, VP9), picture(720, AVC))
        queue().playNow(video())
        assertEquals(pictureOf(1080, AVC) to 1, settled())
        controller.seekTo(PLACE)

        assertEquals(pictureOf(1080, VP9) to 2, failsHere())
        assertEquals(PLACE, controller.lastStartPositionMs)
        // Another place each time: the fake keeps the last one, so the same place would prove nothing.
        controller.seekTo(LATER_PLACE)
        assertEquals(pictureOf(720, AVC) to 3, failsHere())
        assertEquals(LATER_PLACE, controller.lastStartPositionMs)
        assertEquals("a picture that goes on is not worth a message", emptyList<Boolean>(), told())
        controller.seekTo(PLACE)

        assertEquals(SOUND to 4, failsHere())

        assertEquals(PLACE, controller.lastStartPositionMs)
        assertWithItsPicture(false)
        assertEquals(listOf(true), told())
        assertEquals("a TV can be offered", ID, refused.single().item?.item?.id?.value)
    }

    @Test
    fun `at most three other pictures are tried, because nothing plays meanwhile`() = runTest {
        withALadder(picture(1080, AVC), picture(720, AVC), picture(480, AVC), picture(360, AVC), picture(240, AVC))
        queue().playNow(video())
        settled()

        repeat(3) { failsHere() }
        assertEquals(pictureOf(360, AVC) to 4, settled())

        assertEquals(SOUND to 5, failsHere())
    }

    @Test
    fun `a stream looked up again does not go back to the picture that failed, and a fresh start does`() = runTest {
        withALadder(picture(1080, AVC), picture(720, AVC))
        val queue = queue()
        queue.playNow(video())
        settled()
        assertEquals(pictureOf(720, AVC) to 2, failsHere())

        assertEquals(pictureOf(720, AVC) to 3, fails())

        queue.playAt(0, reason = null)
        assertEquals(pictureOf(1080, AVC) to 4, settled())
    }

    @Test
    fun `a file has no other picture, so its sound goes on and the next item follows it`() = runTest {
        filmsPlaying("one", "two")
        controller.seekTo(PLACE)

        assertEquals(fileOf("one") to 2, failsHere())
        assertEquals(PLACE, controller.lastStartPositionMs)
        assertWithItsPicture(false)
        assertEquals(listOf(true), told())

        controller.endCurrent()
        assertEquals(fileOf("two") to 3, settled())
        assertWithItsPicture(true)
    }

    @Test
    fun `when the sound fails too the next item plays, after a tap and by auto-play alike`() = runTest {
        filmsPlaying("one", "two", "three")

        failsHere()
        assertEquals(fileOf("two") to 3, failsHere(CANNOT_HEAR))
        assertEquals("the sound, and then nothing", listOf(true, false), told())

        failsHere()
        assertEquals(fileOf("three") to 5, failsHere(CANNOT_HEAR))
        assertEquals("the second one says neither again", listOf(true, false), told())
    }

    @Test
    fun `a picture that fails and a sound that no decoder takes is nothing at all, so the next item plays`() = runTest {
        filmsPlaying("one", "two", "three")

        assertEquals(fileOf("two") to 2, failsHere(hasSound = false))
        assertEquals(listOf(false), told())

        later(A_MOMENT)
        controller.leaveThePictureOut(CANNOT_SHOW, hasSound = false)
        assertEquals("the same without an error", fileOf("three") to 3, settled())
    }

    @Test
    fun `a sound at an address of its own is tried though the film's own sound has no decoder`() = runTest {
        queue().playNow(film("one", soundAlone = "https://films.test/one/sound.m4a"))
        settled()

        assertEquals("https://films.test/one/sound.m4a" to 2, failsHere(hasSound = false))
        assertEquals(listOf(true), told())
    }

    @Test
    fun `a picture that the player leaves out without an error is told, and only its sound is asked for`() = runTest {
        filmsPlaying("one", "two")
        controller.seekTo(PLACE)
        later(A_MOMENT)

        controller.leaveThePictureOut(CANNOT_SHOW)

        assertEquals(fileOf("one") to 2, settled())
        assertEquals(PLACE, controller.lastStartPositionMs)
        assertWithItsPicture(false)
        assertEquals(listOf(true), told())
    }

    @Test
    fun `nobody who listens is told of a picture that is left out`() = runTest {
        val queue = queue()
        queue.pictureRule.gaveUpOn(MediaItemId("one"))
        queue.playNow(film("one"))
        assertEquals(fileOf("one") to 1, settled())

        controller.leaveThePictureOut(CANNOT_SHOW)

        assertEquals(fileOf("one") to 1, settled())
        assertEquals(emptyList<Boolean>(), told())
    }

    @Test
    fun `with auto-play off it stops after the item, but its sound is still played`() = runTest {
        autoPlay = false
        filmsPlaying("one", "two")

        assertEquals(fileOf("one") to 2, failsHere())
        assertEquals(fileOf("one") to 2, failsHere(CANNOT_HEAR))
        assertEquals(listOf(true, false), told())
    }

    @Test
    fun `the sleep timer's last item is the last one, also when it fails`() = runTest {
        sleepAfter = "one"
        filmsPlaying("one", "two")

        assertEquals(fileOf("one") to 1, failsHere(hasSound = false))
    }

    @Test
    fun `repeat one goes on past an item that fails, instead of trying it for ever`() = runTest {
        repeat = RepeatMode.ONE
        filmsPlaying("one", "two")

        assertEquals(fileOf("two") to 2, failsHere(hasSound = false))
    }

    @Test
    fun `a repeated queue in which nothing plays goes round once at most`() = runTest {
        repeat = RepeatMode.QUEUE
        filmsPlaying("one", "two")
        controller.endCurrent()
        assertEquals(fileOf("two") to 2, settled())

        assertEquals("something played, so it goes round", fileOf("one") to 3, failsHere(hasSound = false))
        assertEquals(fileOf("two") to 4, failsHere(hasSound = false))
        assertEquals("nothing did since, so it stops", fileOf("two") to 4, failsHere(hasSound = false))
    }

    @Test
    fun `an item that was paused when it failed does not start the next one`() = runTest {
        filmsPlaying("one", "two")
        controller.togglePlayPause()

        assertEquals(fileOf("one") to 1, failsHere(hasSound = false))
        assertEquals(listOf(false), told())
    }

    @Test
    fun `items that follow by themselves and fail in the same way are told once, and a tap is always answered`() =
        runTest {
            val queue = filmsPlaying("one", "two", "three")
            failsHere()
            controller.endCurrent()
            settled()

            failsHere()
            assertWithItsPicture(false)
            assertEquals("the second one says nothing", listOf(true), told())

            queue.playAt(2, reason = null)
            settled()
            failsHere()
            assertEquals(listOf(true, true), told())
        }

    @Test
    fun `ten minutes on, or in another way, it is told again`() = runTest {
        filmsPlaying("one", "two", "three")
        failsHere()
        controller.endCurrent()
        settled()
        failsHere(CANNOT_SHOW.copy(format = "HEVC 10-bit"))
        assertEquals(listOf(true, true), told())

        controller.endCurrent()
        settled()
        later(TEN_MINUTES)
        failsHere(CANNOT_SHOW.copy(format = "HEVC 10-bit"))
        assertEquals(listOf(true, true, true), told())
    }

    @Test
    fun `its picture is asked for again on a TV, and when the item is started again`() = runTest {
        val queue = filmsPlaying("one")
        failsHere()
        assertWithItsPicture(false)

        controller.playsOnFlow.value = PlaysOn("a TV", showsPictures = true)
        queue.followTheDevice("a TV")
        settled()
        assertWithItsPicture(true)

        controller.playsOnFlow.value = null
        queue.playAt(0, reason = null)
        settled()
        assertWithItsPicture(true)
    }

    @Test
    fun `a full copy that finishes downloading brings the picture back`() = runTest {
        val queue = filmsPlaying("one")
        failsHere()
        assertWithItsPicture(false)

        onDisk["one"] = LocalCopy("/data/one.mp4")
        controller.togglePlayPause()
        queue.handOverToTheDownload(MediaItemId("one"))

        assertEquals("/data/one.mp4" to 3, settled())
        assertWithItsPicture(true)
    }

    @Test
    fun `a copy at home that does not answer leaves its stream, with its picture, and then the rest`() = runTest {
        homeHeight = 1080
        onItsSite()
        val queue = queue()
        queue.playNow(video())
        assertEquals(HOME to 1, settled())

        assertEquals("one fault does not end it", HOME to 2, fails(reason = Reason.Unreachable))
        assertEquals(STREAM to 3, fails(reason = Reason.Unreachable))

        assertEquals(PLACE, controller.lastStartPositionMs)
        assertWithItsPicture(true)
        assertEquals(MediaItemId(ID) to PlayedFrom.STREAM, queue.playedFrom.value)
        assertEquals(listOf("disk: false", "its stream: true"), asked)
        assertEquals(STREAM to 4, fails())
        assertEquals("the copy at home does not come back", SOUND to 5, fails())
        assertEquals(emptyList<Boolean>(), told())
    }

    @Test
    fun `a copy at home whose picture fails here leaves its stream, with its picture`() = runTest {
        homeHeight = 1080
        onItsSite()
        queue().playNow(video())
        assertEquals(HOME to 1, settled())

        assertEquals(STREAM to 2, failsHere())

        assertWithItsPicture(true)
        assertEquals(emptyList<Boolean>(), told())
    }

    @Test
    fun `and when it has no stream any more, the sound of the copy at home`() = runTest {
        homeHeight = 1080
        queue().playNow(video())
        assertEquals(HOME to 1, settled())

        assertEquals(HOME to 2, failsHere())

        assertWithItsPicture(false)
        assertEquals(listOf(true), told())
    }

    @Test
    fun `a file on the disk that cannot be read is streamed, and with no stream the next item plays`() = runTest {
        onItsSite()
        onItsSite(AFTER)
        listOf(ID, BEFORE).forEach { onDisk[it] = LocalCopy("/data/$it.mp4") }
        queue().playAll(listOf(video(), video(BEFORE), video(AFTER)))
        assertEquals("/data/$ID.mp4" to 1, settled())

        assertEquals(STREAM to 2, fails(reason = Reason.UnreadableCopy))
        assertWithItsPicture(true)

        controller.endCurrent()
        assertEquals("/data/$BEFORE.mp4" to 3, settled())
        assertEquals("it is on no site", streamOf(AFTER) to 4, fails(reason = Reason.UnreadableCopy, id = BEFORE))
    }

    private companion object {
        const val AVC = "avc1.640028"
        const val VP9 = "vp09.00.40.08"
        const val TEN_MINUTES = 600_000L
        val CANNOT_HEAR = PlaybackProblem.CannotDecode(TrackKind.AUDIO, "E-AC-3", "ERROR_CODE_DECODING_FAILED")

        fun pictureOf(height: Int, codec: String) = "https://cdn.example.com/$ID/$height-$codec"
        fun fileOf(id: String) = "https://films.test/$id.mkv"
    }
}
