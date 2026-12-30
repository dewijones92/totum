package com.dewijones92.totum.karaoke

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.KaraokeIds
import com.dewijones92.totum.domain.KaraokeSongId
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.PlayHandle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

/** A made-up page with made-up songs. */
class KaraokePageTest {

    private val files = mutableMapOf(
        "https://songs.example/sing/songs/index.json" to index(entry("tin-boat"), entry("wool-lamp")),
        "https://songs.example/sing/songs/r7/tin-boat.json" to song(
            file("film", "withSinger", "a.mp4"),
            file("film", "withoutSinger", "b.mp4"),
            file("sound", "withSinger", "a.mp3"),
            file("sound", "withoutSinger", "b.mp3"),
        ),
    )
    private var address = "songs.example/sing"
    private val asked = mutableListOf<String>()
    private val page = KaraokePage({ address }) { there ->
        asked += there.value
        files[there.value]?.let { KaraokeAnswer.Ok(it) } ?: KaraokeAnswer.No(KaraokeProblem.NOT_THERE)
    }

    private fun entry(id: String, length: String = "61.5") = """{"id":"$id","title":{"zh":"歌 $id","en":"Song $id"},
        "credit":{"zh":"無名","en":"Nobody"},"seconds":$length,"picture":"r7/$id.jpg","data":"r7/$id.json","new":1}"""

    private fun index(vararg songs: String) = """{"format":1,"songs":[${songs.joinToString()}]}"""

    private fun song(vararg entries: String) =
        """{"format":1,"id":"tin-boat","keys":{"original":0},"files":[${entries.joinToString()}]}"""

    private fun file(
        kind: String,
        content: String,
        name: String,
        speed: String = "normal",
        key: String = "original",
    ): String {
        val type = if (kind == "film") "video/mp4" else "audio/mpeg"
        return """{"address":"media/$name","bytes":9,"type":"$type","seconds":61.5,"kind":"$kind","content":"$content",
            "speed":"$speed","key":"$key"}"""
    }

    private suspend fun lookUp(kind: KaraokeFileKind = KaraokeFileKind.FILM, singer: Singer = Singer.ON) =
        page.lookUp(requireNotNull(KaraokeSongId.parse("tin-boat")), kind, singer)

    private fun KaraokeAnswer<*>.why() = (this as? KaraokeAnswer.No)?.why

    @Test
    fun `the songs are listed in the page's order, with title, credit, length and picture`() = runTest {
        val songs = requireNotNull(page.songs().orNull())

        assertEquals(listOf("tin-boat", "wool-lamp"), songs.map { it.id.value })
        assertEquals("歌 tin-boat · Song tin-boat", songs.first().title.both)
        assertEquals(61.5.seconds, songs.first().length)
        assertEquals("https://songs.example/sing/songs/r7/tin-boat.jpg", songs.first().picture.value)
    }

    @Test
    fun `a song becomes an item that holds its id and no address of the page`() = runTest {
        val item = requireNotNull(page.songs().orNull()).first().toPlayable()

        assertEquals("karaoke:tin-boat", item.item.id.value)
        assertEquals(PlayHandle.Karaoke(requireNotNull(KaraokeSongId.parse("tin-boat"))), item.handle)
        assertNull(item.item.mediaUrl)
        assertEquals(KaraokeIds.PICTURE_HOST, item.item.thumbnailUrl?.host)
        assertEquals("無名 · Nobody", item.item.author)
        assertEquals(MediaContentKind.MUSIC, item.item.contentKind)
    }

    @Test
    fun `the parts are found with a file that starts with the song, and not with one that starts later`() = runTest {
        val at = "https://songs.example/sing/songs/r7/tin-boat.json"
        val film = file("film", "withSinger", "a.mp4")
        assertNull("the page has no parts", lookUp().orNull()?.tracks)

        val parts = """{"content":"piano","speed":"normal","key":"original","type":"audio/mpeg","samples":900,
            "sampleRate":8000,"channels":2,"cutAtStart":0,"pieces":[{"address":"p.mp3","from":0,"samples":900}]}"""
        fun withParts(film: String) = """{"format":1,"files":[$film],"tracks":[$parts]}"""
        files[at] = withParts(film)
        assertEquals(setOf(SongPart.PIANO), lookUp().orNull()?.tracks?.parts)

        files[at] = withParts(film.dropLast(1) + ""","songStartsAt":2.5}""")
        assertEquals("a.mp4", lookUp().orNull()?.choice?.file?.address?.value?.substringAfterLast('/'))
        assertNull("the film starts before the song", lookUp().orNull()?.tracks)
    }

    @Test
    fun `the film with the singer, and the one without, are looked up in today's files`() = runTest {
        val with = requireNotNull(lookUp().orNull())
        val without = requireNotNull(lookUp(singer = Singer.OFF).orNull())

        assertEquals("https://songs.example/sing/songs/r7/media/a.mp4", with.choice.file.address.value)
        assertEquals("https://songs.example/sing/songs/r7/media/b.mp4", without.choice.file.address.value)
        assertEquals(true, with.choice.canSwitch)
        assertEquals(
            "https://songs.example/sing/songs/r7/media/b.mp3",
            lookUp(KaraokeFileKind.SOUND, Singer.OFF).orNull()?.choice?.file?.address?.value,
        )
    }

    @Test
    fun `a new release with new addresses is followed at the next start`() = runTest {
        lookUp()
        files["https://songs.example/sing/songs/index.json"] = index(entry("tin-boat")).replace("r7/", "r8/")
        files["https://songs.example/sing/songs/r8/tin-boat.json"] = song(file("film", "withSinger", "new.mp4"))

        val now = requireNotNull(lookUp().orNull())

        assertEquals("https://songs.example/sing/songs/r8/media/new.mp4", now.choice.file.address.value)
        assertEquals("a song with one film has nothing to switch to", false, now.choice.canSwitch)
    }

    @Test
    fun `a song without a singer plays the version it has`() = runTest {
        files["https://songs.example/sing/songs/r7/tin-boat.json"] = song(file("film", "withoutSinger", "b.mp4"))

        assertEquals(Singer.OFF, lookUp().orNull()?.choice?.file?.singer)
    }

    @Test
    fun `words this version does not know leave out that file or song, not the rest`() = runTest {
        files["https://songs.example/sing/songs/r7/tin-boat.json"] = song(
            file("hologram", "withSinger", "x.holo"),
            file("film", "withChoir", "x.mp4"),
            file("film", "withSinger", "slow.mp4", speed = "slow"),
            file("film", "withSinger", "high.mp4", key = "high"),
            """{"kind":"film"}""",
            file("film", "withSinger", "right.mp4"),
        )
        assertEquals("right.mp4", lookUp().orNull()?.choice?.file?.address?.value?.substringAfterLast('/'))

        files["https://songs.example/sing/songs/index.json"] =
            index("""{"id":"no-title"}""", entry("Bad Id"), entry("no-length", length = "0"), entry("tin-boat"))
        assertEquals(listOf("tin-boat"), page.songs().orNull()?.map { it.id.value })
    }

    @Test
    fun `an address that leaves the page is not followed`() = runTest {
        listOf("https://elsewhere.example/a.mp4", "//elsewhere.example/a.mp4", "/a.mp4", "").forEach { address ->
            files["https://songs.example/sing/songs/r7/tin-boat.json"] =
                song(file("film", "withSinger", "a.mp4").replace("media/a.mp4", address))
            assertEquals(address, KaraokeProblem.NO_FILE_FOR_THIS, lookUp().why())
        }
        assertNull(HttpUrl.of("https://songs.example/a/b").follow("a b"))
    }

    @Test
    fun `each thing that can be wrong has its own reason`() = runTest {
        files["https://songs.example/sing/songs/r7/tin-boat.json"] = song()
        assertEquals(KaraokeProblem.NO_FILE_FOR_THIS, lookUp().why())
        files.remove("https://songs.example/sing/songs/r7/tin-boat.json")
        assertEquals(KaraokeProblem.NOT_THERE, lookUp().why())
        files["https://songs.example/sing/songs/index.json"] = index(entry("wool-lamp"))
        assertEquals(KaraokeProblem.SONG_IS_GONE, lookUp().why())
        files["https://songs.example/sing/songs/index.json"] = """{"format":2,"list":[]}"""
        assertEquals(KaraokeProblem.NEWER_THAN_THIS_APP, page.songs().why())
        listOf("<html>", "{}", """{"format":1}""", "[]").forEach { text ->
            files["https://songs.example/sing/songs/index.json"] = text
            assertEquals(text, KaraokeProblem.NOT_UNDERSTOOD, page.songs().why())
        }
        address = ""
        asked.clear()
        assertEquals(KaraokeProblem.NO_ADDRESS, page.songs().why())
        assertEquals("nothing is asked without an address", emptyList<String>(), asked)
    }
}
