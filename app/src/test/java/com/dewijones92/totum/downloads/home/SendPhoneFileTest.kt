package com.dewijones92.totum.downloads.home

import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.home.PhoneDecoder
import com.dewijones92.totum.domain.PhoneMediaEntry
import com.dewijones92.totum.domain.PhoneMediaIds
import com.dewijones92.totum.domain.PhoneMediaKind
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.phoneFileForThePi
import com.dewijones92.totum.domain.toPlayableOrNull
import com.dewijones92.totum.innertube.auth.AccessToken
import com.dewijones92.totum.innertube.auth.OAuthTokens
import com.dewijones92.totum.innertube.auth.RefreshToken
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class SendPhoneFileTest {

    private class Notices : HomeNotices {
        val said = mutableListOf<String>()
        override fun started(title: String) { said += "started $title" }
        override fun ready(title: String) { said += "ready $title" }
        override fun refused(title: String, why: String) { said += "refused $title: $why" }
        override fun problem(key: String, text: String) { said += "problem $text" }
        override fun uploading(title: String, percent: Int?) { said += "uploading $title $percent" }
    }

    private val api = FakeHomeApi()
    private val notices = Notices()
    private val local = FakeDownloadManager()
    private val operations = Operations()
    private val tokens = OAuthTokens(AccessToken("a"), RefreshToken("r"), 9)
    private val files = mutableListOf<File>()

    @After
    fun tidy() = files.forEach { it.delete() }

    private fun home(scope: kotlinx.coroutines.CoroutineScope) = HomeDownloads(
        api,
        PhoneSide({ tokens }, { listOf(PhoneDecoder("avc", 1080, true)) }, { false }, copyOnWifi = { true }),
        local,
        operations,
        notices,
        scope,
        Pacing(pollMs = 1),
    )

    private fun phoneAudio(bytes: Int = 2_000): PlayableItem {
        val file = File.createTempFile("ants", ".m4a").apply { writeBytes(ByteArray(bytes)) }
        files += file
        return PhoneMediaEntry(
            kind = PhoneMediaKind.AUDIO,
            key = PhoneMediaIds.keyOf("f-1", file.path),
            title = "Five Hungry Ants",
            path = file.path,
            uri = "content://x/1",
            artist = "Kids Songs",
        ).toPlayableOrNull()!!
    }

    @Test
    fun `a phone audio file is uploaded to the Pi under a Pi-safe id, and the phone keeps its file`() = runTest {
        val item = phoneAudio()
        val home = home(this)
        home.refresh("start")

        home.sendPhoneFile(item)
        advanceUntilIdle()

        val piId = item.phoneFileForThePi()!!.playable.item.id.value
        assertEquals(listOf(piId), api.uploaded)
        assertTrue(piId.startsWith("home-file:audio:"))
        assertEquals(listOf("ready Five Hungry Ants"), notices.said.filter { it.startsWith("ready") })
        assertTrue("the phone file is still there", File(item.phoneFileForThePi()!!.phonePath).isFile)
    }

    @Test
    fun `what goes to the Pi names no path on the phone`() = runTest {
        val item = phoneAudio()
        val home = home(this)
        home.refresh("start")

        home.sendPhoneFile(item)
        advanceUntilIdle()

        val sent = item.phoneFileForThePi()!!.playable.toBackup()
        val everything = listOfNotNull(sent.itemId, sent.handle, sent.mediaUrl, sent.thumbnailUrl, sent.sourceUrl)
        val path = File(item.phoneFileForThePi()!!.phonePath).parent!!
        assertTrue(everything.toString(), everything.none { path in it })
    }

    @Test
    fun `the copy shows on the one progress strip and ends done`() = runTest {
        val ended = mutableListOf<Pair<OperationKind, String>>()
        val collector = launch { operations.ended.collect { ended += it.kind to it.subject } }
        val home = home(this)
        home.refresh("start")

        home.sendPhoneFile(phoneAudio())
        advanceUntilIdle()

        assertEquals(listOf(OperationKind.HOME_UPLOAD to "Five Hungry Ants"), ended)
        collector.cancel()
    }

    @Test
    fun `a file bigger than the Pi's room is refused with the reason and nothing is sent`() = runTest {
        api.uploadLimit = 500
        val home = home(this)
        home.refresh("start")

        home.sendPhoneFile(phoneAudio(bytes = 2_000))
        advanceUntilIdle()

        assertTrue(api.uploaded.isEmpty())
        val said = notices.said.single { it.startsWith("refused") }
        assertTrue(said, "more than the Pi has room for" in said)
    }

    @Test
    fun `a file the Pi already has is not sent again`() = runTest {
        val item = phoneAudio()
        val forThePi = item.phoneFileForThePi()!!.playable
        api.listed = listOf(HomeJob(forThePi.item.id.value, forThePi.toBackup(), HomeJobState.DONE, true, 5, 5))
        val home = home(this)
        home.refresh("start")

        home.sendPhoneFile(item)
        advanceUntilIdle()

        assertTrue(api.uploaded.isEmpty())
        assertEquals(listOf("ready Five Hungry Ants"), notices.said.filter { it.startsWith("ready") })
    }

    @Test
    fun `a phone file that has gone is refused, not sent as nothing`() = runTest {
        val item = phoneAudio()
        File(item.phoneFileForThePi()!!.phonePath).delete()
        val home = home(this)
        home.refresh("start")

        home.sendPhoneFile(item)
        advanceUntilIdle()

        assertTrue(api.uploaded.isEmpty())
        assertTrue(notices.said.single { it.startsWith("refused") }.contains("no longer on this phone"))
    }

    @Test
    fun `an item that is not a phone file is left alone`() = runTest {
        val web = com.dewijones92.totum.domain.PlayableItem(
            com.dewijones92.totum.domain.MediaItem(
                com.dewijones92.totum.domain.MediaItemId("abcdefghijk"),
                com.dewijones92.totum.domain.SourceId("s"),
                "A film",
                publishedAt = null,
                duration = null,
            ),
            com.dewijones92.totum.domain.PlayHandle.Podcast(),
        )
        val home = home(this)

        home.sendPhoneFile(web)
        advanceUntilIdle()

        assertTrue(api.uploaded.isEmpty())
        assertTrue(notices.said.isEmpty())
    }

    @Test
    fun `the log says the size, the room, and how long the copy took`() = runTest {
        Breadcrumbs.clear()
        val home = home(this)
        home.refresh("start")

        home.sendPhoneFile(phoneAudio(bytes = 2_000))
        advanceUntilIdle()

        val lines = Breadcrumbs.snapshot().map { it.message }
        assertTrue(lines.toString(), lines.any { "copying a phone audio file to the Pi" in it && "2000B" in it })
        assertTrue(lines.toString(), lines.any { "the Pi has it" in it && "ms)" in it })
    }
}
