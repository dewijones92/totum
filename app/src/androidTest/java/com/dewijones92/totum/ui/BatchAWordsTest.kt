package com.dewijones92.totum.ui

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.domain.ChosenWay
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayReason
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.jobs.tidyDetail
import com.dewijones92.totum.live.liveTagText
import com.dewijones92.totum.playback.PlaysOn
import com.dewijones92.totum.queue.QueueNotice
import com.dewijones92.totum.queue.QueueTidy
import com.dewijones92.totum.queue.ReachedOn
import com.dewijones92.totum.queue.SentTo
import com.dewijones92.totum.tell.Message
import com.dewijones92.totum.ui.common.RowRefusal
import com.dewijones92.totum.ui.common.asMessage
import com.dewijones92.totum.ui.common.backLabel
import com.dewijones92.totum.ui.common.modeWords
import com.dewijones92.totum.ui.common.noticeMessage
import com.dewijones92.totum.ui.common.phrase
import com.dewijones92.totum.ui.common.shareListMessage
import com.dewijones92.totum.ui.common.words
import com.dewijones92.totum.video.LiveTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class BatchAWordsTest {

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private fun playable(title: String) = PlayableItem(
        MediaItem(MediaItemId(title), SourceId("s"), title, publishedAt = null, duration = null),
        PlayHandle.Podcast(),
    )

    @Test
    fun `an already queued item says whether it is playing next or where it is`() {
        val item = playable("Zib")

        assertEquals(
            "▶️ “Zib” is already playing",
            context.noticeMessage(QueueNotice.AlreadyQueued(item, 1, true, false))
        )
        assertEquals("⏭️ “Zib” is already next", context.noticeMessage(QueueNotice.AlreadyQueued(item, 2, false, true)))
        assertEquals(
            "📌 “Zib” is already queued at #7. Move it up?",
            context.noticeMessage(QueueNotice.AlreadyQueued(item, 7, false, false)),
        )
    }

    @Test
    fun `what a row could not do is said with the name last`() {
        val item = playable("Zib").item

        assertEquals("❌ There is nothing to play in “Zib”", RowRefusal.NothingToPlay(item).words(context.resources))
        assertTrue(RowRefusal.NoSource(item).words(context.resources).endsWith(" of “Zib”"))
        assertEquals("❌ 1 left out: nothing to play in it", RowRefusal.LeftOut(1).words(context.resources))
        assertEquals("❌ 3 left out: nothing to play in them", RowRefusal.LeftOut(3).words(context.resources))
    }

    @Test
    fun `an item the TV would not play is named with the TV and the reason`() {
        assertEquals(
            "⏭️ Zib would not play on Living room: cannot play this",
            context.noticeMessage(QueueNotice.WouldNotPlayThere(playable("Zib"), "Living room", "cannot play this")),
        )
        assertEquals(
            "⏭️ Zib would not play on the TV: cannot play this",
            context.noticeMessage(QueueNotice.WouldNotPlayThere(playable("Zib"), null, "cannot play this")),
        )
        assertEquals(
            "⏭️ Zib was passed over: its file is no longer on this phone",
            context.noticeMessage(QueueNotice.FileIsGone(playable("Zib"))),
        )
    }

    @Test
    fun `an item that goes on as sound names the device and nothing when that is this phone`() {
        assertEquals(
            "🎧 Zib goes on as sound on Living room: its picture could not be loaded",
            context.noticeMessage(QueueNotice.StaysWithoutItsPicture(playable("Zib"), "Living room")),
        )
        assertEquals(
            "🎧 Zib goes on as sound: its picture could not be loaded",
            context.noticeMessage(QueueNotice.StaysWithoutItsPicture(playable("Zib"), null)),
        )
    }

    @Test
    fun `Listen and Watch say what they change where it plays`() {
        val speaker = PlaysOn("Kitchen", showsPictures = false)
        val tv = PlaysOn("Living room", showsPictures = true)
        val noScreen = "📺 Watch mode on. Kitchen has no screen, so it plays the sound only"

        assertEquals("📺 Watch mode on", context.modeWords(listen = false, on = null))
        assertEquals("📺 Watching on Living room", context.modeWords(listen = false, on = tv))
        assertEquals(noScreen, context.modeWords(listen = false, on = speaker))
        assertEquals(noScreen, context.noticeMessage(QueueNotice.NoScreenThere(speaker)))
        assertEquals("🎧 Listen mode on", context.modeWords(listen = true, on = speaker))
    }

    @Test
    fun `what a TV would not play is told as a failure and only the newest for one TV has to wait`() {
        fun refused(title: String, device: String?): Message.Failure {
            val notice = QueueNotice.WouldNotPlayThere(playable(title), device, "cannot play this")
            return notice.asMessage("words") as Message.Failure
        }

        assertEquals(refused("Zib", "Living room").about, refused("Stilt Mop", "Living room").about)
        assertNotEquals(refused("Zib", "Living room").about, refused("Zib", "Bedroom").about)
    }

    @Test
    fun `a bulk add says how many were already queued in the singular and the plural`() {
        assertEquals("📌 1 item was already queued", context.noticeMessage(QueueNotice.SomeAlreadyQueued(1)))
        assertEquals("📌 4 items were already queued", context.noticeMessage(QueueNotice.SomeAlreadyQueued(4)))
    }

    @Test
    fun `a jump to a place from elsewhere names the device when it is known`() {
        val fromBar = ReachedOn("a", "🔈 Bar", insteadMs = 720_000)
        val onTheTv = fromBar.copy(playsOn = SentTo("lg-tv", "📺 LG TV"))
        assertEquals("↩️ 12:00 instead", context.backLabel(fromBar))
        assertNull(context.backLabel(fromBar.copy(insteadMs = null)))
        assertEquals(
            "▶️ Carried on from 40:00 on 📺 LG TV, reached on 🔈 Bar",
            context.noticeMessage(QueueNotice.CarriedOn(2_400_000, onTheTv)),
        )
        assertEquals(
            "▶️ Carried on from 40:00, reached on 🔈 Bar",
            context.noticeMessage(QueueNotice.CarriedOn(2_400_000, fromBar)),
        )
        assertEquals(
            "▶️ Carried on from 40:00, watched elsewhere",
            context.noticeMessage(QueueNotice.CarriedOn(2_400_000)),
        )
    }

    @Test
    fun `a shared list is a title then numbered lines`() {
        val message = context.resources.shareListMessage("Pond Show", listOf(playable("A").item, playable("B").item))

        assertEquals("Pond Show\n1. A\n2. B", message)
    }

    @Test
    fun `a shared list stops at a hundred and says how many more`() {
        val items = (1..101).map { playable("T$it").item }
        val lines = context.resources.shareListMessage("Big", items).lines()

        assertEquals("Big", lines.first())
        assertEquals("100. T100", lines[100])
        assertEquals("➕ and 1 more", lines.last())
        assertEquals(102, lines.size)

        val plural = context.resources.shareListMessage("Bigger", (1..130).map { playable("T$it").item }).lines().last()
        assertEquals("➕ and 30 more", plural)
    }

    @Test
    fun `a list of exactly a hundred has no more line and the title can be shielded`() {
        val items = (1..100).map { playable("T$it").item }

        assertFalse(context.resources.shareListMessage("Exact", items).contains("more"))
        assertTrue(context.resources.shareListMessage("S", items.take(2)) { "hidden" }.endsWith("2. hidden"))
    }

    @Test
    fun `every reason is a sentence that names its group or source when it has one`() {
        fun sentence(reason: PlayReason?): String {
            val phrase = reason.phrase()
            val detail = phrase.detail
            val res = if (detail != null) phrase.withDetail else phrase.withoutDetail
            return detail?.let { context.getString(res, it) } ?: context.getString(res)
        }

        assertEquals("▶️ You tapped it.", sentence(PlayReason.Chosen(ChosenWay.TAP)))
        assertEquals("⏭️ Next in the Pond Show group.", sentence(PlayReason.Next("Pond Show")))
        assertEquals("⏭️ Next in your queue.", sentence(PlayReason.Next(null)))
        assertEquals(
            "⏮️ You went back to the one before it in the Pond Show group.",
            sentence(PlayReason.Previous("Pond Show"))
        )
        assertEquals("🔂 Repeat one is on, so it played again.", sentence(PlayReason.RepeatOne))
        assertEquals(
            "🔁 Repeat group is on, so the Pond Show group started again.",
            sentence(PlayReason.RepeatGroup("Pond Show"))
        )
        assertEquals("🧭 Explore picked it, related to Zib.", sentence(PlayReason.Explore("Zib")))
        assertEquals("🧭 Explore picked it, related to what was playing.", sentence(PlayReason.Explore(null)))
        assertEquals("📻 Radio · Jazz picked it.", sentence(PlayReason.Radio("Radio · Jazz")))
        assertEquals(
            "📥 It is a new upload from something you follow, played from your New group.",
            sentence(PlayReason.NewUpload)
        )
        assertTrue(sentence(null).startsWith("❔ Totum has no record"))
    }

    @Test
    fun `no two reasons share a sentence`() {
        val sentences = ChosenWay.entries.map { way ->
            context.getString(PlayReason.Chosen(way).phrase().withoutDetail)
        }

        assertEquals(sentences.size, sentences.toSet().size)
    }

    @Test
    fun `the live tag reads live was live starts soon or starts at a time`() {
        assertEquals("🔴 LIVE", context.liveTagText(LiveTag.Live))
        assertEquals("⏺️ WAS LIVE", context.liveTagText(LiveTag.WasLive))
        assertEquals("🔴 STARTS SOON", context.liveTagText(LiveTag.StartsSoon(null)))
        val timed = context.liveTagText(LiveTag.StartsSoon(Instant.now().plusSeconds(3_600)))
        assertTrue(timed, timed.startsWith("🔴 STARTS ") && timed != "🔴 STARTS SOON")
    }

    @Test
    fun `the tidy line says what moved what was cleared both or nothing`() {
        assertEquals("12 played items left the queue", tidyDetail(context, QueueTidy.Result(12, 0)))
        assertEquals("1 played item left the queue", tidyDetail(context, QueueTidy.Result(1, 0)))
        assertEquals("3 failed downloads cleared", tidyDetail(context, QueueTidy.Result(0, 3)))
        assertEquals(
            "12 played items left the queue, 3 failed downloads cleared",
            tidyDetail(context, QueueTidy.Result(12, 3)),
        )
        assertEquals("nothing to tidy", tidyDetail(context, QueueTidy.Result(0, 0)))
    }
}
