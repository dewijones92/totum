package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.sending.Reason

internal class CannotConvert(val why: Reason, message: String, cause: Throwable? = null) :
    IllegalStateException(message, cause)

/**
 * A picture the device cannot play, made into plain H.264 while it is watched. It has pieces of a fixed length, so the
 * device can be told all of them before there is one.
 */
internal class ConvertedPicture(
    private val engine: PictureEngine,
    private val label: String,
    private val pace: ConvertPace,
    private val now: () -> Long = System::currentTimeMillis,
    private val idleMs: Long = IDLE_MS,
    private val fallsBehind: (why: String) -> Unit = {},
) : RemuxedVideo {
    private lateinit var made: Making
    private val turn = pace.Turn()

    lateinit var source: PictureProbe
        private set

    val shape: ConvertedShape get() = made.shape

    override val codecs: String get() = CodecStrings.avc(made.config).orEmpty()
    override val width: Int get() = shape.width
    override val height: Int get() = shape.height
    override val durationMs: Long get() = made.endUs / MICROS_PER_MILLI
    override val timeline: List<VideoSegment> get() = (0 until made.pieces).map {
        val startMs = it * PIECE_MS
        VideoSegment(startMs, if (it == made.pieces - 1) durationMs - startMs else PIECE_MS)
    }
    override val describe: String get() = "$codecs $shape, converted from $source by ${engine.summary}"

    /** Makes the first piece, so what this phone cannot do is known before the device is told about it. */
    fun prepare(maxHeight: Int, measuredKbps: Int?, soundUs: Long?) {
        source = lookedAt()
        val endUs = soundUs ?: source.durationUs.takeIf { it != UNKNOWN_US }
            ?: throw CannotConvert(Reason.CANNOT_BE_READ, "nothing says how long $source is")
        val offered = ConvertedShapes.of(source, maxHeight, measuredKbps)
        val shapes = offered.filter { pace.keepsUpWith(source, it) }
        Diag.log("cast", "dewidebug picture $label: $source for a device that takes ${maxHeight}p can become $shapes")
        var refused: ShapeRefused? = null
        shapes.forEach { shape ->
            val trying = Making(shape, endUs, isLast = shape == offered.last())
            if (pace.oneByOne(trying::keepsUp)) {
                made = trying
                return
            }
            refused = trying.refused
        }
        throw noneWillDo(refused, offered.last())
    }

    private fun noneWillDo(refused: ShapeRefused?, smallest: ConvertedShape) = if (refused == null) {
        CannotConvert(Reason.TOO_SLOW, "this phone is too slow for $source, even at $smallest")
    } else {
        CannotConvert(Reason.CANNOT_BE_READ, "no size of $source is taken: ${refused.message}", refused)
    }

    override fun init(): ByteArray {
        val entry = Fmp4.visualEntry("avc1", width, height, Boxes.box("avcC", made.config))
        return Fmp4.init("vide", FrameClock.MILLISECONDS.timescale, entry, width, height)
    }

    override fun segment(n: Int, read: RangeReader): ByteArray = made.onDemand.get(n)

    fun close() {
        if (::made.isInitialized) made.onDemand.close()
        engine.close()
    }

    private fun lookedAt(): PictureProbe = try {
        engine.probe()
    } catch (e: java.io.IOException) {
        throw CannotConvert(Reason.CANNOT_BE_READ, "the picture cannot be read: ${e.message}", e)
    } catch (e: IllegalStateException) {
        throw CannotConvert(Reason.CANNOT_BE_READ, "the picture cannot be read: ${e.message}", e)
    }

    private inner class Making(val shape: ConvertedShape, val endUs: Long, isLast: Boolean) : MadeInPieces {
        val onDemand = PiecesOnDemand("picture", label, this, null, AHEAD, keepBehind = 1, WAIT_MS, idleMs)
        private val watch = pace.Watch("picture $label at $shape") { why ->
            pace.wasTooMuch(source, shape)
            fallsBehind(why)
        }

        @Volatile private var trial: ConvertPace.Trial? = pace.Trial(isLast, turn)

        @Volatile private var parameters: AvcBytes.Parameters? = null

        var refused: ShapeRefused? = null
            private set

        val config: ByteArray get() = AvcBytes.config(checkNotNull(parameters) { "no picture was made yet" })

        /** Sound often lasts a bit longer than the picture. A rest so short may have no picture, so it is no piece. */
        override val pieces: Int
            get() = ((endUs + PIECE_US - FrameSchedule.LONGEST_HOLE_US) / PIECE_US).toInt().coerceAtLeast(1)

        fun keepsUp(): Boolean = try {
            val began = now()
            onDemand.get(0)
            Diag.log("cast", "dewidebug picture $label: its first piece at $shape was made in ${now() - began}ms")
            true
        } catch (e: IllegalStateException) {
            onDemand.close()
            val causes = generateSequence<Throwable>(e) { it.cause }
            refused = causes.firstNotNullOfOrNull { it as? ShapeRefused }
            val slow = causes.firstNotNullOfOrNull { it as? TooSlow }
            if (slow == null && refused == null) {
                throw CannotConvert(Reason.CANNOT_BE_READ, "it could not be converted: ${e.message}", e)
            }
            Diag.warn(
                "cast",
                "dewidebug picture $label: $shape is too much for this phone (${e.message}) [alone=${slow?.wasAlone}]",
            )
            // An encoder also refuses when others hold what it needs, so only slowness says something of the next film.
            if (slow?.wasAlone == true) pace.wasTooMuch(source, shape)
            false
        }

        override fun placeUs(piece: Int): Long = piece * PIECE_US

        override fun askedFor(piece: Int): Long = placeUs(piece)

        override fun make(first: Int, sourceUs: Long, trustedEndUs: Long?, run: PieceRun) {
            val cutting = Cutting(first, run)
            turn.begins()
            try {
                engine.convert(ConvertPlan(shape, label, sourceUs, endUs, trustedEndUs), cutting)
            } finally {
                turn.ends()
            }
            if (!run.stale()) cutting.finish()
        }

        override fun pastTheEnd(piece: Int, last: Int): ByteArray =
            error("picture $label ends with piece $last, there is no $piece")

        private inner class Cutting(private val first: Int, private val run: PieceRun) : ConvertSink {
            private var piece = first
            private var frames = ArrayList<VideoFrame>()
            private var ahead: AvcBytes.Parameters? = null
            private var busySince = now()
            private var readNs = 0L

            override val nextKeyUs: Long
                get() = when {
                    frames.isEmpty() -> placeUs(piece)
                    piece == pieces - 1 -> Long.MAX_VALUE
                    else -> placeUs(piece + 1)
                }

            override fun stale(): Boolean = run.stale()

            override fun waitWhileAhead() {
                val before = now()
                run.waitWhileAhead(piece)
                busySince += now() - before
            }

            override fun hasRead(ns: Long) {
                readNs += ns
                trial?.hasRead(ns)
            }

            override fun parameters(bytes: ByteArray) {
                val said = AvcBytes.parametersIn(AvcBytes.units(bytes))
                if (!said.complete) return
                val inTheHead = parameters ?: said.also { parameters = it }
                ahead = said.takeUnless(inTheHead::sameAs)
            }

            override fun picture(atUs: Long, key: Boolean, bytes: ByteArray) {
                trial?.made(atUs)
                val units = AvcBytes.units(bytes)
                if (key) parameters(bytes)
                if (frames.isEmpty() && !key) return
                if (key && frames.isNotEmpty() && atUs >= nextKeyUs) publish(untilMs = atUs / MICROS_PER_MILLI)
                check(atUs < placeUs(piece + 2)) { "the encoder gave no key frame since piece $piece began" }
                frames += VideoFrame(atUs / MICROS_PER_MILLI, key, AvcBytes.sample(units, ahead.takeIf { key }))
            }

            fun finish() {
                if (frames.isNotEmpty()) publish(untilMs = endUs / MICROS_PER_MILLI)
                run.ended()
            }

            private fun publish(untilMs: Long) {
                val lastFor = (untilMs - frames.last().ptsMs).coerceAtLeast(1)
                run.publish(piece, Fmp4.videoSegment(piece + 1, frames, lastFor, FrameClock.MILLISECONDS))
                // The first piece of a run waits for the source and the codecs, so it says nothing of the pace.
                val wasAlone = turn.wasAlone()
                if (piece > first) watch.made(PIECE_MS, ConvertPace.Took(now() - busySince, readNs), wasAlone)
                trial = null
                busySince = now()
                readNs = 0
                frames = ArrayList()
                piece++
            }
        }
    }

    companion object {
        const val PIECE_MS = 4_000L
        const val PIECE_US = PIECE_MS * 1_000L
        private const val AHEAD = 3
        private const val WAIT_MS = 20_000L

        /** A phone has few codecs, and the next film needs them. */
        private const val IDLE_MS = 30_000L
        private const val MICROS_PER_MILLI = 1_000L
    }
}
