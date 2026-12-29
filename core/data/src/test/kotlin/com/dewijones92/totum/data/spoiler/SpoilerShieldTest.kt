package com.dewijones92.totum.data.spoiler

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.ask.AskOutcome
import com.dewijones92.totum.data.backup.titleOf
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.backup.toPlayable
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.minutes

class SpoilerShieldTest {

    private val channelUrl = HttpUrl.parse("https://www.youtube.com/channel/UCaaaaaaaaaaaaaaaaaaaaaa")!!
    private val asked = mutableListOf<List<SpoilerQuery>>()
    private var reply: AskOutcome<SpoilerAnswer> = AskOutcome.Failed("not set")
    private val watched = mutableSetOf<String>()
    private var now = 1_000L

    private fun TestScope.shield(store: ShieldStore = InMemoryShieldStore()) = SpoilerShield(
        store = store,
        check = { batch ->
            asked += batch
            reply
        },
        watched = { it.value in watched },
        scope = this,
        clock = { now },
        debounceMs = 10,
    )

    private fun item(
        id: String,
        title: String,
        author: String = "Tennis Tub",
        sourceUrl: HttpUrl? = channelUrl,
    ) = MediaItem(
        id = MediaItemId(id),
        sourceId = SourceId("feed"),
        title = title,
        publishedAt = null,
        duration = 90.minutes,
        author = author,
        sourceUrl = sourceUrl,
        thumbnailUrl = HttpUrl.parse("https://img.example/$id.jpg"),
    )

    private fun answerWith(vararg verdicts: SpoilerVerdict) = AskOutcome.Answered(SpoilerAnswer(verdicts.toList()), 1)

    @Test
    fun `an item from a channel that is not shielded is shown as it is`() = runTest {
        val shield = shield()
        val face = shield.face(item("a", "Alcobar beats Sollner"))
        assertEquals("Alcobar beats Sollner", face.title)
        assertFalse(face.shielded)
        assertFalse(face.blurThumbnail)
        assertEquals(90.minutes, face.duration)
        assertEquals(face.thumbnailUrl, face.artworkUrl)
    }

    @Test
    fun `a karaoke song is never hidden and never asked about, even by the name of a shielded channel`() = runTest {
        val shield = shield()
        shield.setChannel(ShieldedChannel("UCaaaaaaaaaaaaaaaaaaaaaa", "Tennis Tub"), on = true)
        val song = item("karaoke:tin-boat", "Tin boat", sourceUrl = null)

        assertEquals("Tin boat", shield.face(song).title)
        assertFalse(shield.isShielded(song))
        assertTrue(shield.face(item("a", "Alcobar beats Sollner", sourceUrl = null)).shielded)
        advanceUntilIdle()

        assertEquals(listOf("a"), asked.flatten().map { it.id })
    }

    @Test
    fun `a shielded item is hidden at once, blurred, with no length, and asked about once`() = runTest {
        val shield = shield()
        shield.setChannel(ShieldedChannel("UCaaaaaaaaaaaaaaaaaaaaaa", "Tennis Tub"), on = true)
        val first = shield.face(item("a", "Alcobar beats Sollner"))
        shield.face(item("a", "Alcobar beats Sollner"))
        assertEquals(SpoilerRules.NEUTRAL, first.title)
        assertTrue(first.shielded)
        assertTrue(first.blurThumbnail)
        assertNull(first.duration)
        assertNull(first.artworkUrl)
        reply = answerWith(SpoilerVerdict("a", true, "Alcobar v Sollner"))
        advanceUntilIdle()
        assertEquals(listOf(listOf(SpoilerQuery("a", "Alcobar beats Sollner", "Tennis Tub"))), asked)
        assertEquals("Alcobar v Sollner", shield.face(item("a", "Alcobar beats Sollner")).title)
    }

    @Test
    fun `a channel is matched by its id or by its name when the item names no channel link`() = runTest {
        val shield = shield()
        shield.setChannel(ShieldedChannel(id = null, name = "tennis tub"), on = true)
        assertTrue(shield.isShielded(item("a", "x", author = "Tennis Tub", sourceUrl = null)))
        assertFalse(shield.isShielded(item("b", "x", author = "Someone Else", sourceUrl = null)))
    }

    @Test
    fun `a stored item with no author is known by its channel link`() = runTest {
        val shield = shield()
        shield.setChannel(ShieldedChannel("UCaaaaaaaaaaaaaaaaaaaaaa", "Tennis Tub"), on = true)
        val nameless = item("a", "Alcobar beats Sollner").copy(author = null)
        val stored = PlayableItem(nameless, PlayHandle.Podcast()).toBackup()

        assertEquals(SpoilerRules.NEUTRAL, shield.titleOf(stored))
        assertEquals("Alcobar beats Sollner", shield.titleOf(stored.copy(sourceUrl = null)))
    }

    @Test
    fun `a stored item that cannot be rebuilt is still known by its author`() = runTest {
        val shield = shield()
        shield.setChannel(ShieldedChannel("UCaaaaaaaaaaaaaaaaaaaaaa", "Tennis Tub"), on = true)
        val stored = PlayableItem(item("a", "Alcobar beats Sollner"), PlayHandle.Video(channelUrl)).toBackup()
        val broken = stored.copy(handle = null)

        assertNull(broken.toPlayable())
        assertEquals(SpoilerRules.NEUTRAL, shield.titleOf(broken))
    }

    @Test
    fun `a watched item and a revealed item show their real title`() = runTest {
        val shield = shield()
        shield.setChannel(ShieldedChannel("UCaaaaaaaaaaaaaaaaaaaaaa", "Tennis Tub"), on = true)
        watched += "w"
        assertEquals("real", shield.face(item("w", "real")).title)
        shield.reveal(MediaItemId("r"))
        assertEquals("real", shield.face(item("r", "real")).title)
        shield.hideAgain(MediaItemId("r"))
        assertTrue(shield.face(item("r", "real")).shielded)
    }

    @Test
    fun `a failed check leaves the title hidden and waits for the retry time`() = runTest {
        val shield = shield()
        shield.setChannel(ShieldedChannel("UCaaaaaaaaaaaaaaaaaaaaaa", "Tennis Tub"), on = true)
        shield.face(item("a", "Alcobar beats Sollner"))
        advanceUntilIdle()
        assertEquals(1, asked.size)
        assertEquals(SpoilerRules.NEUTRAL, shield.face(item("a", "Alcobar beats Sollner")).title)
        advanceUntilIdle()
        assertEquals(1, asked.size)
        now += 11 * 60_000
        shield.face(item("a", "Alcobar beats Sollner"))
        advanceUntilIdle()
        assertEquals(2, asked.size)
    }

    @Test
    fun `a rewrite that names a result is replaced and an item with no verdict stays hidden`() =
        runTest(StandardTestDispatcher()) {
            val shield = shield()
            shield.setChannel(ShieldedChannel("UCaaaaaaaaaaaaaaaaaaaaaa", "Tennis Tub"), on = true)
            reply = answerWith(SpoilerVerdict("a", true, "Alcobar wins v Sollner"))
            shield.face(item("a", "Alcobar beats Sollner"))
            shield.face(item("b", "Zorelev v Monselli"))
            advanceUntilIdle()
            assertEquals(SpoilerRules.NEUTRAL, shield.face(item("a", "Alcobar beats Sollner")).title)
            assertEquals(listOf("a"), shield.state.value.safe.keys.toList())
        }

    @Test
    fun `what is known is kept in the store and the channel list survives a restart`() = runTest {
        val store = InMemoryShieldStore()
        val before = shield(store)
        before.setChannel(ShieldedChannel("UCaaaaaaaaaaaaaaaaaaaaaa", "Tennis Tub"), on = true)
        reply = answerWith(SpoilerVerdict("a", true, "Alcobar v Sollner"))
        before.face(item("a", "Alcobar beats Sollner"))
        advanceUntilIdle()
        val again = shield(store)
        assertTrue(again.channelShielded("UCaaaaaaaaaaaaaaaaaaaaaa", null))
        assertEquals("Alcobar v Sollner", again.face(item("a", "Alcobar beats Sollner")).title)
    }

    @Test
    fun `titles stored by older rules are judged again, once`() = runTest {
        val store = InMemoryShieldStore(
            ShieldState(
                channels = listOf(ShieldedChannel("UCaaaaaaaaaaaaaaaaaaaaaa", "Tennis Tub")),
                safe = mapOf(
                    "a" to StoredTitle("Tollan - Final", spoils = true, at = 1),
                    "b" to StoredTitle("Almstedt v Corvane | Final", spoils = true, at = 2),
                    "c" to StoredTitle("Corvane's speech after the final", spoils = false, at = 3),
                    "d" to StoredTitle(SpoilerRules.NEUTRAL, spoils = true, at = 4),
                ),
            ),
        )
        val shield = shield(store)
        val shown = listOf("a", "b", "c", "d").map { shield.face(item(it, "Tollan reaches final")).title }
        assertEquals(listOf("Tollan", "Almstedt v Corvane | Final", "Corvane's speech", SpoilerRules.NEUTRAL), shown)
        assertEquals("Tollan", shield.safeTitleOf("a"))
        assertEquals(SpoilerRules.VERSION, store.load().rules)
        assertEquals("Tollan", store.load().safe.getValue("a").title)
        assertTrue(asked.isEmpty())
    }

    @Test
    fun `switching a channel off shows its titles again`() = runTest {
        val shield = shield()
        val channel = ShieldedChannel("UCaaaaaaaaaaaaaaaaaaaaaa", "Tennis Tub")
        shield.setChannel(channel, on = true)
        shield.setChannel(channel, on = false)
        assertFalse(shield.face(item("a", "Alcobar beats Sollner")).shielded)
    }
}
