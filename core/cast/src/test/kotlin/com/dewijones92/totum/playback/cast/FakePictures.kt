package com.dewijones92.totum.playback.cast

import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** Time that passes only when a fake engine works. */
internal class WorkClock {
    private val ms = AtomicLong()
    fun now(): Long = ms.get()
    fun works(forMs: Long) {
        ms.addAndGet(forMs)
    }
}

/**
 * Makes 25 pictures a second that are a few bytes each. [speed] is how many times faster than real time it is, and
 * [readShare] how much of its time it waits for the source. The film has pictures up to [lastsUs].
 */
internal class FakePictureEngine(
    private val source: PictureProbe = PictureProbe("video/hevc", 3840, 2160, 20_000_000L),
    private val clock: WorkClock = WorkClock(),
    private val keyAfter: Int = 0,
    private val lastsUs: Long = Long.MAX_VALUE,
    private val readShare: Double = 0.0,
    private val speed: (ConvertPlan, atUs: Long) -> Double = { _, _ -> 10.0 },
) : PictureEngine {
    val plans = CopyOnWriteArrayList<ConvertPlan>()

    @Volatile var closed = false

    /** How many runs hold its codecs. */
    val open = AtomicInteger()

    /** From the second run on the encoder says something else about itself. */
    var changesItsMind = false

    override val summary: String get() = "fake"
    override fun probe(): PictureProbe = source

    override fun convert(plan: ConvertPlan, sink: ConvertSink) {
        plans += plan
        open.incrementAndGet()
        try {
            makePictures(plan, sink)
        } finally {
            open.decrementAndGet()
        }
    }

    private fun makePictures(plan: ConvertPlan, sink: ConvertSink) {
        val pps = if (changesItsMind && plans.size > 1) OTHER_PPS else PPS
        sink.parameters(START + SPS + START + pps)
        var late = 0
        val schedule = FrameSchedule(plan.startUs, plan.endUs, mostFps = 30)
        val film = sequence {
            for (atUs in plan.startUs until minOf(plan.endUs, lastsUs) step FRAME_US) {
                schedule.takes(atUs)
                yield(atUs)
            }
            yieldAll(schedule.rest())
        }
        for (atUs in film) {
            if (sink.stale()) return
            val tookMs = (FRAME_US / 1_000 / speed(plan, atUs)).toLong()
            clock.works(tookMs)
            sink.hasRead((tookMs * readShare * 1_000_000).toLong())
            val due = atUs >= sink.nextKeyUs
            val key = due && late++ >= keyAfter || atUs == plan.startUs
            if (key) late = 0
            sink.picture(atUs, key, START + if (key) KEY else OTHER)
            sink.waitWhileAhead()
        }
    }

    override fun close() {
        closed = true
    }

    companion object {
        const val FRAME_US = 40_000L
        val START = byteArrayOf(0, 0, 0, 1)
        val SPS = byteArrayOf(0x67, 0x42, 0x00, 0x1F, 0x11)
        val PPS = byteArrayOf(0x68, 0x22, 0x33)
        val OTHER_PPS = byteArrayOf(0x68, 0x44, 0x55)
        val KEY = byteArrayOf(0x65, 0x01, 0x02)
        val OTHER = byteArrayOf(0x41, 0x03)
    }
}

internal class FakePictures(
    override var tooHot: Boolean = false,
    private val opens: (source: String) -> PictureEngine = { FakePictureEngine() },
) : PictureEngines {
    val opened = CopyOnWriteArrayList<PictureEngine>()
    override fun open(mediaId: String, source: String, label: String): PictureEngine =
        opens(source).also { opened += it }
}
