package com.dewijones92.totum.data.ask.state

import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.data.backup.BackupPlaylist
import com.dewijones92.totum.data.backup.BackupProgress
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.diagnostics.StateDump
import com.dewijones92.totum.data.download.DownloadRecord
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.KaraokeIds
import com.dewijones92.totum.domain.KaraokeSongId
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.toPlayableOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A made-up song with a title too short for a secret, by a made-up band that also has an ordinary video (ADR 305). */
class AKaraokeSongIsNotNamedTest {

    private val songId = requireNotNull(KaraokeSongId.parse("tin-boat"))
    private val song: PlayableItem = requireNotNull(
        MediaItem(
            id = KaraokeIds.id(songId),
            sourceId = KaraokeIds.SOURCE,
            title = "Zinc",
            publishedAt = null,
            duration = null,
            author = BAND,
            thumbnailUrl = KaraokeIds.picture(songId),
            contentKind = MediaContentKind.MUSIC,
        ).toPlayableOrNull(),
    )
    private val video = StateTestData.media("v9", "Wool lamp live", author = BAND)

    private fun listen(title: String, itemId: String) = ListenFact(
        atMs = StateTestData.NOW - 5_000,
        title = title,
        author = BAND,
        source = "a source",
        album = null,
        kind = "music",
        watched = true,
        heardMs = 90_000,
        durationMs = 200_000,
        counted = true,
        itemId = itemId,
    )

    private val inputs = StateTestData.inputs(
        listens = listOf(listen("Zinc", song.item.id.value), listen("Wool lamp live", "v9")),
        events = listOf(
            Breadcrumbs.Entry(StateTestData.NOW - 900, "queue", "queued \"Zinc\" by $BAND, a Zinc roof", 1),
        ),
        secrets = listOf(song.item.id.value, "/tin-boat"),
        names = listOf("Zinc", BAND),
    ).let { inputs ->
        inputs.copy(
            backup = inputs.backup.copy(
                history = listOf(song.toBackup(), video.toBackup()),
                playlists = listOf(BackupPlaylist("Road trip", listOf(song.toBackup()))),
                progress = listOf(BackupProgress(song.item.id.value, 30_000, 200_000)),
                settings = mapOf("pins.v1" to """[{"id":"karaoke:tin-boat","label":"Zinc"}]"""),
            ),
            queue = QueueSnapshot(listOf(QueueEntry(song), QueueEntry(video)), currentIndex = 0),
            downloaded = emptyList(),
            records = listOf(DownloadRecord(song, DownloadState.Failed("no Zinc here"))),
            trail = listOf(song),
            trailCursor = 0,
        )
    }

    private val state = AppStateBuilder.build(inputs).json

    private fun JsonObject.rows(part: String): List<JsonObject> =
        (getValue(part) as? JsonArray ?: getValue(part).jsonObject.getValue("items").jsonArray).map { it.jsonObject }

    private fun JsonObject.text(key: String) = get(key)?.jsonPrimitive?.content

    @Test
    fun `no list that Ask is given names the song`() {
        listOf("queue", "history", "downloads", "progress", "trail", "listens").forEach { part ->
            assertEquals(part, KaraokeIds.UNNAMED, state.rows(part).first().text("title"))
        }
        listOf("queue", "history", "downloads", "progress", "trail").forEach { part ->
            assertEquals(part, KaraokeIds.UNNAMED_ID, state.rows(part).first().text("itemId"))
        }
        val everything = state.toString()
        assertFalse(everything, "tin-boat" in everything)
        assertFalse(everything, "Zinc" in everything.replace("a Zinc roof", ""))
    }

    @Test
    fun `how it was played stays`() {
        val row = state.rows("queue").first()

        assertEquals("30000", row.text("positionMs"))
        assertEquals("true", row.text("current"))
        assertEquals("music", row.text("kind"))
        assertEquals("90000", state.rows("listens").first().text("heardMs"))
    }

    @Test
    fun `an ordinary video of the same band keeps its name and its band`() {
        listOf("queue", "history", "listens").forEach { part ->
            val row = state.rows(part).last()
            assertEquals(part, "Wool lamp live" to BAND, row.text("title") to row.text("author"))
        }
    }

    @Test
    fun `free text loses the band, and the short title only where it is told as a name`() {
        val said = state.rows("events").single().text("message")

        assertEquals("queued \"<secret>\" by <secret>, a Zinc roof", said)
    }

    @Test
    fun `a state dump names it nowhere, in the backup, the state or a preference file`() {
        val dump = StateDump.build(
            inputs,
            mapOf(
                "totum_pins" to mapOf(
                    "moments" to """[{"id":"m1","itemId":"karaoke:tin-boat","title":"Zinc","positionMs":4000}]""",
                    "older" to """[{"id":"karaoke:tin-boat","itemId":null,"title":"Zinc","author":"$BAND"}]""",
                ),
            ),
        )

        val text = StateDump.unpack(dump.gzipped).toString()

        assertFalse(text, "tin-boat" in text)
        assertFalse(text, "\"Zinc\"" in text)
        assertFalse(text, BAND in text)
        assertTrue(text, "Wool lamp live" in text)
        assertTrue(text, "\"positionMs\":4000" in text)
    }

    private companion object {
        const val BAND = "The Made Up Band"
    }
}
