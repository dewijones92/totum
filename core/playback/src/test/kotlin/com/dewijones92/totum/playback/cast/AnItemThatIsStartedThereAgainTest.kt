package com.dewijones92.totum.playback.cast

import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import com.dewijones92.totum.domain.sending.Receiver
import com.dewijones92.totum.playback.SoundSettings
import com.dewijones92.totum.playback.Ticker
import com.dewijones92.totum.playback.VolumeBoost
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.util.concurrent.Executor

/** A talk plays on a TV, then another one, the boost is switched, and the first one is started again at its place. */
@OptIn(UnstableApi::class)
class AnItemThatIsStartedThereAgainTest {

    /** Half of what the TV had of the talk was silence, so it is at half the place there. */
    private val half = CastTimeline(cuts = true) { 3_600_000_000L }.apply {
        anchor(tvUs = 0, sourceUs = 0)
        anchor(tvUs = 900_000_000, sourceUs = 1_800_000_000)
    }
    private val timelines = mutableMapOf<String, CastTimeline>()
    private val sent = object : WhatWasSent {
        override fun soundOf(mediaId: String) = SoundGiven(isAskedFor = mediaId in timelines, cuts = true)
        override fun captionsOf(mediaId: String): CaptionsGiven? = null
        override fun renewSound(mediaId: String) = Unit
        override fun sameAgain(mediaId: String) = Unit
    }
    private var boost = VolumeBoost.OFF
    private val held = HeldThere(sent, SilencesChosen(), { 0 }) { MadeWith(SoundSettings(boost = boost)) }
    private val tv = FakeCastControl()
    private val waiting = mutableListOf<Runnable>()
    private var atOnce = true
    private var hasAnAddress = true
    private val nearby = bridge(
        urlFor = { item, _ -> if (hasAnAddress) addressOf(item.id) else null },
        io = Executor { if (atOnce) it.run() else waiting += it },
        leaveItsPieces = { id, tvMs -> timelines.remove(id)?.sourceFor(tvMs * 1_000)?.div(1_000) ?: tvMs },
        startsAfresh = held::startsAfresh,
    )

    private fun addressOf(id: String): NearbyStream {
        timelines[id] = half
        held.opened(id)
        held.asked(id)
        return NearbyStream("http://192.168.0.5:8765/c/$id/hls.m3u8", direct = false, picture = false)
    }

    private var look: Runnable? = null
    private val ticker = object : Ticker {
        override fun later(task: Runnable, delayMs: Long) {
            if (delayMs == HeardAtOnce.QUIET_MS) look = task
        }
        override fun cancel(task: Runnable) = Unit
    }
    private val recorder = SendingRecorder(Receiver("Plain TV")) { }
    private val heard = HeardAtOnce(held, ::there, { recorder }, ticker) { 0 }

    private fun there(): PlaysAndHolds? {
        val now = nearby.snapshot()
        val isThere = now.playbackState == Player.STATE_READY || now.playbackState == Player.STATE_BUFFERING
        val item = now.items.getOrNull(now.index)?.takeIf { isThere } ?: return null
        return PlaysAndHolds(
            PlaysThere(item.id, now.playWhenReady, isPlaying = false, leftMs = 600_000),
            fetchAgain = null,
            sendAgain = nearby::sendAgain,
        )
    }

    /** As the app starts an item: it is set, made ready and then told to play. */
    private fun starts(id: String, atMs: Long) {
        nearby.setMediaItems(listOf(FakeItem(id, id)), startIndex = 0, startPositionMs = atMs)
        nearby.prepare()
        if (!heard.beforeItPlays()) nearby.setPlayWhenReady(true)
        heard.playerSays()
    }

    private val startedAt: List<String>
        get() = tv.calls.filter { it.startsWith("load:") }
            .map { "${it.substringAfter("/c/").substringBefore('/')} ${it.substringAfterLast('|')}" }

    @Test
    fun `it begins where it is told to, and is sent once`() {
        nearby.attach(tv)
        starts("talk", 0)
        starts("another", 0)
        nearby.setPlayWhenReady(false)
        boost = VolumeBoost.AUTO
        atOnce = false

        starts("talk", 1_000_000)
        waiting.toList().forEach(Runnable::run)
        look?.run()

        assertEquals(listOf("talk 0", "another 0", "talk 1000000"), startedAt)
    }

    @Test
    fun `also when the boost is switched while its address is still being looked for`() {
        nearby.attach(tv)
        starts("talk", 0)
        starts("another", 0)
        atOnce = false

        starts("talk", 1_000_000)
        boost = VolumeBoost.AUTO
        heard.changed("the boost is on")
        look?.run()
        waiting.toList().forEach(Runnable::run)
        heard.playerSays()
        look?.run()

        assertEquals(listOf("talk 0", "another 0", "talk 1000000"), startedAt)
    }

    @Test
    fun `the item of a queue that is jumped to counts as started afresh too`() {
        nearby.attach(tv)
        starts("talk", 0)
        nearby.setMediaItems(listOf("another", "talk").map { FakeItem(it, it) }, startIndex = 0, startPositionMs = 0)
        boost = VolumeBoost.AUTO
        atOnce = false

        nearby.seek(1, 1_000_000)
        look?.run()
        heard.changed("the boost is on")
        look?.run()
        waiting.toList().forEach(Runnable::run)

        assertEquals("talk 1000000", startedAt.last())
        assertEquals(3, startedAt.size)
    }

    @Test
    fun `set after a jump on a player that was not made ready, it is sent and does not stay unopened`() {
        nearby.attach(tv)
        nearby.setMediaItems(listOf("another", "third").map { FakeItem(it, it) }, startIndex = 0, startPositionMs = 0)
        nearby.seek(1, 0)

        starts("talk", 1_000_000)

        assertEquals("talk 1000000", startedAt.last())
        assertEquals(1, startedAt.count { it.startsWith("talk") })
        assertNotEquals(Held.NotYet, held.of("talk"))
    }

    @Test
    fun `an item without an address at first counts as opened once it has one`() {
        nearby.attach(tv)
        hasAnAddress = false
        starts("talk", 1_000_000)
        assertEquals(Held.NotYet, held.of("talk"))

        hasAnAddress = true
        nearby.setPlayWhenReady(true)

        assertEquals(listOf("talk 1000000"), startedAt)
        assertNotEquals(Held.NotYet, held.of("talk"))
    }
}
