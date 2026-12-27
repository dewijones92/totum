package com.dewijones92.totum.playback.cast

import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceInputStream
import androidx.media3.datasource.DataSpec
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.playback.EXTRA_AUDIO_ONLY
import com.dewijones92.totum.playback.PlaybackCache
import com.dewijones92.totum.playback.SilenceCuttingAudioProcessor
import com.dewijones92.totum.playback.VolumeBoost
import com.dewijones92.totum.playback.cast.control.FileKind
import com.dewijones92.totum.playback.cast.control.NoOriginal
import com.dewijones92.totum.playback.cast.control.TakesFile
import com.dewijones92.totum.playback.cast.control.TakesFiles
import com.dewijones92.totum.playback.putPicture
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList

@UnstableApi
@RunWith(AndroidJUnit4::class)
class WhatANearbyTvIsToldAboutThePictureTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val files = mutableListOf<File>()
    private val sources = mutableListOf<CastHttpServer>()
    private val askedOfTheSource = CopyOnWriteArrayList<String?>()

    private val homeServer = object : PublicCastApi {
        override fun start(request: CastOutStart) =
            CastOutAnswer(CastOutAnswer.PUBLIC, "https://$HOME/cast-out/ab/hls.m3u8", "a-session")

        override fun end(sessionIds: List<String>) = Unit
    }

    private val streams = CastStreams(
        context = instrumentation.targetContext,
        boost = { VolumeBoost.OFF },
        skipSilence = { false },
        newCutter = { SilenceCuttingAudioProcessor() },
        host = CastHost(instrumentation.targetContext),
        tvs = CastStatus { },
        publicRoute = PublicCastRoute({ true }, { HOME }, { true }, { false }, homeServer),
    )

    @After
    fun tidy() {
        streams.stopAll()
        sources.forEach { it.stop() }
        files.forEach(File::delete)
    }

    private fun onThisPhone(asset: String): String {
        val file = File(instrumentation.targetContext.cacheDir, asset).also(files::add)
        instrumentation.context.assets.open(asset).use { from -> file.outputStream().use(from::copyTo) }
        return file.absolutePath
    }

    @Test
    fun aSpeakerGetsTheSoundTotumWorksOnAndATvGetsTheFile() {
        val song = onThisPhone("keyframes-every-5s-sound-only.m4a")
        val item = MediaItem.Builder().setMediaId("a-podcast").setUri(song).build()
        val speaker = object : TakesFiles {
            override fun takes(file: FileKind) = TakesFile.As(file.type)
            override val takesNone = NoOriginal.NO_SCREEN
        }

        val there = checkNotNull(streams.urlForNearby(item, "A speaker", CastFormat.HLS, speaker)).url
        val onATv = checkNotNull(streams.urlForNearby(item, "A TV", CastFormat.HLS)).url

        assertEquals("hls.m3u8", there.substringAfterLast('/'))
        assertEquals("original.m4a", onATv.substringAfterLast('/'))
    }

    private fun songAt(host: String, givesParts: Boolean): String {
        val file = File(onThisPhone("keyframes-every-5s-sound-only.m4a"))
        val source = CastHttpServer(
            { request ->
                askedOfTheSource += request.header("range")
                LocalRanges.reply(file, request.header("range").takeIf { givesParts }, "audio/mp4")
            },
            InetAddress.getByName(host),
        )
        sources += source
        return "http://$host:${source.start(0)}/song.m4a"
    }

    private fun sentAs(url: String): String {
        val item = MediaItem.Builder().setMediaId(url).setUri(url).build()
        return checkNotNull(streams.urlForNearby(item, "A TV", CastFormat.HLS)).url.substringAfterLast('/')
    }

    @Test
    fun aSongIsSentAsItIsOnlyFromAPlaceThatGivesPartsOfIt() {
        assertEquals("original.m4a", sentAs(songAt(NOT_KEPT, givesParts = true)))
        assertEquals("hls.m3u8", sentAs(songAt(NOT_KEPT, givesParts = false)))
    }

    private fun holdOnThisPhone(url: String) {
        val source = cachedHttpFactory(instrumentation.targetContext).createDataSource()
        DataSourceInputStream(source, DataSpec(url.toUri())).use { it.readBytes() }
        assertTrue(
            "the phone holds the start of $url",
            PlaybackCache.heldFrom(instrumentation.targetContext, url, 0L) > 0L,
        )
    }

    @Test
    fun aSongThePhoneAlreadyHoldsIsStillAskedForInPartsWhereItComesFrom() {
        val inParts = songAt(KEPT, givesParts = true)
        val whole = songAt(KEPT, givesParts = false)
        holdOnThisPhone(inParts)
        holdOnThisPhone(whole)
        askedOfTheSource.clear()

        assertEquals("original.m4a", sentAs(inParts))
        assertEquals("hls.m3u8", sentAs(whole))

        assertEquals("each place is asked for one byte", 2, askedOfTheSource.count { it == "bytes=0-0" })
    }

    private fun hasPicture(
        uri: String,
        mediaType: Int = MediaMetadata.MEDIA_TYPE_PODCAST_EPISODE,
        listening: Boolean = false,
        id: String = "an-item",
        knew: Picture = Picture.UNKNOWN,
    ): Boolean {
        val extras = android.os.Bundle().apply {
            putBoolean(EXTRA_AUDIO_ONLY, listening)
            putPicture(knew)
        }
        val item = MediaItem.Builder()
            .setMediaId(id)
            .setUri(uri)
            .setMediaMetadata(MediaMetadata.Builder().setMediaType(mediaType).build())
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setExtras(extras).build())
            .build()
        return checkNotNull(streams.urlForNearby(item, "A TV", CastFormat.HLS)) { "no address for a TV" }.picture
    }

    @Test
    fun whatThePhoneServesIsToldByWhatIsInTheFile() {
        val film = onThisPhone("keyframes-every-5s.mp4")
        val song = onThisPhone("keyframes-every-5s-sound-only.m4a")

        assertEquals(true, hasPicture(film))
        assertEquals(false, hasPicture(film, listening = true))
        assertEquals(false, hasPicture(song))
    }

    @Test
    fun whatTheHomeServerServesIsToldByWhatTheItemIs() {
        val torrent = "https://$HOME/torrents/film.mkv"
        val stream = "https://$HOME/items/42/stream"

        assertEquals("a film of a torrent", true, hasPicture(torrent))
        assertEquals("a film from Jellyfin", true, hasPicture(stream, id = "jellyfin:42"))
        assertEquals("a video", true, hasPicture(stream, mediaType = MediaMetadata.MEDIA_TYPE_VIDEO))
        assertEquals("a film that is listened to", false, hasPicture(torrent, listening = true))
        assertEquals("a talk", false, hasPicture("https://$HOME/talks/talk.mp3"))
    }

    @Test
    fun aCopyOnTheHomeServerIsToldByWhatWasKnownBeforeItsAddressChanged() {
        val copy = "https://$HOME/fetch/files?id=torrent%3Aab12%3A0"
        val id = "torrent:ab12:0"
        val video = MediaMetadata.MEDIA_TYPE_VIDEO

        assertEquals("a film", true, hasPicture(copy, id = id, knew = Picture.YES))
        assertEquals("listened to", false, hasPicture(copy, listening = true, id = id, knew = Picture.YES))
        assertEquals("only its sound was kept", false, hasPicture(copy, video, knew = Picture.NO))
        assertEquals("nothing was passed on", false, hasPicture(copy, id = id))
        assertEquals("nothing passed on, a video", true, hasPicture(copy, video))
        assertEquals("nothing passed on, Jellyfin", true, hasPicture(copy, id = "jellyfin:42"))
    }

    private companion object {
        const val HOME = "home.example"
        const val NOT_KEPT = "127.0.0.1"
        const val KEPT = "127.0.0.2"
    }
}
