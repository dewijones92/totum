package com.dewijones92.totum.diagnostics

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.morning.InboxEntry
import com.dewijones92.totum.data.morning.MorningState
import com.dewijones92.totum.data.spoiler.ShieldState
import com.dewijones92.totum.data.spoiler.ShieldedChannel
import com.dewijones92.totum.data.spoiler.StoredTitle
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.sending.Part
import com.dewijones92.totum.domain.sending.Receiver
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.SendingText
import com.dewijones92.totum.domain.sending.inOneLine
import com.dewijones92.totum.jobs.LastRun
import com.dewijones92.totum.targets.DeviceMark
import com.dewijones92.totum.targets.DeviceMarkState
import org.junit.Assert.assertEquals
import org.junit.Test

class FeatureDiagnosticsTest {

    @Test
    fun `a report can say what the morning job, the shield, the jobs and the targets were doing`() {
        val now = 10_000_000L
        val out = featureDiagnostics(
            morning = MorningState(
                digest = true,
                forYou = false,
                inbox = listOf(InboxEntry("Tennis", "a", "A", false, now - 1)),
                picked = mapOf("X" to 1L),
                lastDigestAt = 5L,
            ),
            shield = ShieldState(
                channels = listOf(ShieldedChannel("UC1", "Tennis Tub")),
                safe = mapOf("a" to StoredTitle("t", true, 1), "b" to StoredTitle("u", false, 2)),
                revealed = setOf("c"),
            ),
            signedInToHome = false,
            jobs = mapOf("morning" to LastRun(now - 120_000, false, "❌ No home server", null)),
            targets = listOf(TargetState(Target("kitchen", "Kitchen"), linked = true, problem = "no answer")),
            nowMs = now,
        )

        assertEquals("true", out["morning.digestOn"])
        assertEquals("1", out["morning.inbox"])
        assertEquals("Tennis Tub", out["spoiler.channels"])
        assertEquals("2", out["spoiler.safeTitlesKnown"])
        assertEquals("false", out["spoiler.canWriteSafeTitles"])
        assertEquals("FAILED 2 min ago: ❌ No home server", out["job.morning"])
        assertEquals(
            "Kitchen linked=true playing=false entries=0 stillToCome=0 problem=no answer",
            out["targets.kitchen"],
        )
    }

    @Test
    fun `a target says how many entries it holds and how many of them are still to come, as two numbers`() {
        val entries = listOf("a", "b", "c").map { TargetEntry(podcast(it).toBackup()) }
        val out = featureDiagnostics(
            morning = MorningState(),
            shield = ShieldState(),
            signedInToHome = true,
            jobs = emptyMap(),
            targets = listOf(TargetState(Target("lg-tv", "LG TV"), entries = entries, at = 1, playing = true)),
            nowMs = 0,
        )

        assertEquals(
            "LG TV linked=false playing=true entries=3 stillToCome=1 problem=none",
            out["targets.lg-tv"],
        )
    }

    @Test
    fun `a report says whether overnight summaries are on, and they start off`() {
        fun on(state: MorningState) = featureDiagnostics(
            morning = state,
            shield = ShieldState(),
            signedInToHome = true,
            jobs = emptyMap(),
            targets = emptyList(),
            nowMs = 0,
        )["morning.overnightSummariesOn"]

        assertEquals("false", on(MorningState()))
        assertEquals("true", on(MorningState(overnightSummaries = true)))
    }

    private fun podcast(id: String) = PlayableItem(
        MediaItem(MediaItemId(id), SourceId("feed"), "Episode $id", publishedAt = null, duration = null),
        PlayHandle.Podcast(audioUrl = HttpUrl.of("https://example.com/$id.mp3")),
    )

    @Test
    fun `a report says which device each marked item shows, so a missing or wrong badge can be found`() {
        val out = featureDiagnostics(
            morning = MorningState(),
            shield = ShieldState(),
            signedInToHome = true,
            jobs = emptyMap(),
            targets = emptyList(),
            nowMs = 0,
            deviceMarks = mapOf(
                "a" to DeviceMark("lg-tv", "📺 LG TV", 0, DeviceMarkState.PAUSED, positionMs = 2_470_000),
                "b" to DeviceMark("phone", "📱 This phone", 0, DeviceMarkState.PLAYED),
            ),
        )

        assertEquals("2", out["deviceMarks.count"])
        assertEquals("starting=0 playing=0 paused=1 played=1", out["deviceMarks.byState"])
        assertEquals("paused on lg-tv at=2470000ms", out["deviceMarks.item.a"])
        assertEquals("played on phone at=0ms", out["deviceMarks.item.b"])
    }

    @Test
    fun `a report says what is sent to a TV, from this phone and from the Pi`() {
        fun to(name: String) = Sending("ep-1", Receiver(name, SendWay.DLNA), picture = Part.NotThere)
        fun report(sending: Sending?) = featureDiagnostics(
            morning = MorningState(),
            shield = ShieldState(),
            signedInToHome = true,
            jobs = emptyMap(),
            targets = listOf(
                TargetState(Target("lg-tv", "LG TV"), sendingText = SendingText.write(to("LG TV"))),
                TargetState(Target("kitchen", "Kitchen")),
            ),
            nowMs = 0,
            sending = sending,
        )

        assertEquals(to("Bedroom TV").inOneLine(), report(to("Bedroom TV"))["cast.sending"])
        assertEquals("nothing is sent from this phone", report(null)["cast.sending"])
        assertEquals(to("LG TV").inOneLine(), report(null)["targets.lg-tv.sending"])
        assertEquals(null, report(null)["targets.kitchen.sending"])
    }
}
