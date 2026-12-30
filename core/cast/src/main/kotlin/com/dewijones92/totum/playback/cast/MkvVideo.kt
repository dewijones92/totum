@file:Suppress(
    "MagicNumber",
    "LongParameterList",
    "CyclomaticComplexMethod",
    "ThrowsCount",
    "LoopWithTooManyJumpStatements",
)

package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.control.Sounds
import java.io.ByteArrayOutputStream

internal class MkvVideo private constructor(
    override val codecs: String,
    override val width: Int,
    override val height: Int,
    private val sampleEntry: ByteArray,
    private val track: Long,
    private val cues: List<Cue>,
    private val end: Long,
    private val scaleNs: Long,
    private val frameMs: Long,
    override val durationMs: Long,
    private val clock: FrameClock,
    override val sound: String?,
) : RemuxedVideo {
    data class Cue(val timeMs: Long, val offset: Long)

    override val timeline: List<VideoSegment> = cues.mapIndexed { i, cue ->
        VideoSegment(cue.timeMs, ((cues.getOrNull(i + 1)?.timeMs ?: durationMs) - cue.timeMs).coerceAtLeast(frameMs))
    }

    override val describe: String
        get() = "$codecs ${width}x$height MKV, ${cues.size} cue(s), remuxed on demand, timed at ${clock.describe}"

    override fun init(): ByteArray = Fmp4.init("vide", clock.timescale, sampleEntry, width, height)

    override fun segment(n: Int, read: RangeReader): ByteArray {
        val from = cues[n].offset
        val to = cues.getOrNull(n + 1)?.offset ?: end
        val frames = Clusters.frames(read.read(ByteSpan(from, to - 1)), track, scaleNs)
        if (frames.isEmpty()) throw UnreadableLayout("MKV segment $n ($from..$to) holds no frames of track $track")
        if (!frames.first().key) {
            com.dewijones92.totum.common.Diag.warn(
                "cast",
                "MKV segment $n does not start on a keyframe"
            )
        }
        return Fmp4.videoSegment(n + 1, frames, frameMs, clock)
    }

    companion object {
        private const val NANOS_PER_MS = 1_000_000L
        private const val DEFAULT_SCALE_NS = 1_000_000L
        private const val FALLBACK_FRAME_MS = 40L
        private const val CUE_HEAD = 16L

        private const val MAX_FETCHED_ELEMENT = 4L * 1024 * 1024
        private const val HEX = 16

        private class Fetched(val bytes: ByteArray, val element: Ebml.Element)

        private fun topLevel(head: ByteArray, from: Int): List<Ebml.Element> {
            val found = ArrayList<Ebml.Element>()
            var at = from
            while (at < head.size) {
                val id = runCatching { Ebml.id(head, at) }.getOrNull() ?: break
                if (id.value == Ebml.CLUSTER) break
                val size = runCatching { Ebml.size(head, id.next) }.getOrNull() ?: break
                if (size.unknown) break
                val declaredEnd = size.next + size.value
                found += Ebml.Element(
                    id.value,
                    size.next,
                    minOf(declaredEnd, head.size.toLong()).toInt(),
                    declaredEnd = declaredEnd,
                )
                if (declaredEnd > head.size) break
                at = declaredEnd.toInt()
            }
            return found
        }

        private fun locate(
            label: String,
            id: Long,
            name: String,
            head: ByteArray,
            parts: List<Ebml.Element>,
            seeks: Map<Long, Long>,
            segmentStart: Long,
            read: RangeReader,
        ): Fetched? {
            parts.firstOrNull { it.id == id && it.declaredEnd <= head.size }?.let { return Fetched(head, it) }
            val at = seeks[id]?.let { segmentStart + it } ?: return null
            val started = System.currentTimeMillis()
            val top = rangeOf(head, name, at) { read.read(ByteSpan(at, at + CUE_HEAD - 1)) }
            val found = Ebml.id(top, 0)
            if (found.value != id) throw UnreadableLayout("MKV seek head points at ${found.value}, not $name")
            val size = Ebml.size(top, found.next)
            if (size.unknown || size.value > MAX_FETCHED_ELEMENT) {
                throw UnreadableLayout(
                    "MKV $name claims ${if (size.unknown) "an unknown size" else "${size.value} bytes"}"
                )
            }
            val last = at + size.next + size.value - 1
            val whole = rangeOf(head, name, at) { read.read(ByteSpan(at, last)) }
            Diag.log(
                "cast",
                "dewidebug $label: MKV $name ${if (name.endsWith("s")) "are" else "is"} not in the first " +
                    "${head.size} bytes; the SeekHead names ${if (name.endsWith("s")) "them" else "it"} at " +
                    "$at, so bytes $at-$last (${whole.size} bytes) were fetched by range in " +
                    "${System.currentTimeMillis() - started}ms",
            )
            return Fetched(whole, Ebml.Element(id, size.next, size.next + size.value.toInt()))
        }

        private fun rangeOf(head: ByteArray, name: String, at: Long, fetch: () -> ByteArray): ByteArray = try {
            fetch()
        } catch (e: java.io.IOException) {
            throw UnreadableLayout(
                "MKV $name ${if (name.endsWith("s")) "are" else "is"} not in its first ${head.size} bytes " +
                    "and the source would not give the range at $at " +
                    "for it (${e.message}); a source that answers byte ranges is needed",
                e,
            )
        }

        fun probe(head: ByteArray, read: RangeReader, label: String = "mkv"): MkvVideo? {
            val segment = Ebml.children(head, 0, head.size).drop(1).firstOrNull { it.id == Ebml.SEGMENT }
                ?: throw UnreadableLayout("MKV has no Segment in its first ${head.size} bytes")
            val parts = topLevel(head, segment.dataStart)
            val seeks = parts.firstOrNull { it.id == Ebml.SEEK_HEAD && it.declaredEnd <= head.size }
                ?.let { Ebml.seekTargets(head, it) }.orEmpty()
            fun named(id: Long) = seeks[id]?.let { segment.dataStart + it } ?: "nowhere"
            val held = parts.joinToString("+") { "0x${it.id.toString(HEX)}" }.ifEmpty { "no elements" }
            Diag.log(
                "cast",
                "dewidebug $label: MKV SeekHead (segment data starts at ${segment.dataStart}) names " +
                    "Info at ${named(INFO)}, Tracks at ${named(Ebml.TRACKS)}, Cues at ${named(Ebml.CUES)}; " +
                    "the head holds $held",
            )
            fun find(id: Long, name: String) =
                locate(label, id, name, head, parts, seeks, segment.dataStart.toLong(), read)
            val infoFound = find(INFO, "Info")
            val info = infoFound?.let { Ebml.fields(it.bytes, it.element) }.orEmpty()
            val infoBytes = infoFound?.bytes ?: head
            val scale = info[TIMECODE_SCALE]?.let { Ebml.uint(infoBytes, it.dataStart, it.length) } ?: DEFAULT_SCALE_NS
            val units = info[DURATION]?.let { Ebml.float(infoBytes, it.dataStart, it.length) } ?: 0.0
            val tracksFound = find(Ebml.TRACKS, "Tracks")
                ?: throw UnreadableLayout(
                    "MKV Tracks are not in its first ${head.size} bytes and its SeekHead names no position for them"
                )
            val video = videoTrack(tracksFound.bytes, tracksFound.element) ?: return null
            val cuesAt = seeks[Ebml.CUES]?.let { segment.dataStart + it }
                ?: throw UnreadableLayout("MKV names no Cues, so it cannot be cut into segments")
            val segmentEnd = if (segment.unknownSize) {
                throw UnreadableLayout("MKV Segment has an unknown size")
            } else {
                segment.declaredEnd
            }
            val cues = readCues(read, cuesAt, segment.dataStart.toLong(), video.number, scale)
            if (cues.isEmpty()) throw UnreadableLayout("MKV Cues name no point on video track ${video.number}")
            return MkvVideo(
                codecs = video.codecs,
                width = video.width,
                height = video.height,
                sampleEntry = video.sampleEntry,
                track = video.number,
                cues = cues,
                end = minOf(segmentEnd, cuesAt.takeIf { it > cues.last().offset } ?: segmentEnd),
                scaleNs = scale,
                frameMs = video.defaultDurationNs?.let { (it + NANOS_PER_MS / 2) / NANOS_PER_MS } ?: FALLBACK_FRAME_MS,
                clock = FrameClock.of(video.defaultDurationNs),
                durationMs = (units * scale / NANOS_PER_MS).toLong(),
                sound = soundTrack(tracksFound.bytes, tracksFound.element),
            )
        }

        private class VideoTrack(
            val number: Long,
            val codecs: String,
            val width: Int,
            val height: Int,
            val sampleEntry: ByteArray,
            val defaultDurationNs: Long?,
        )

        private fun videoTrack(head: ByteArray, tracks: Ebml.Element): VideoTrack? {
            val entry = Ebml.children(head, tracks.dataStart, tracks.dataEnd)
                .filter { it.id == Ebml.TRACK_ENTRY }
                .map { Ebml.fields(head, it) }
                .firstOrNull { f -> f[TRACK_TYPE]?.let { Ebml.uint(head, it.dataStart, it.length) } == TYPE_VIDEO }
                ?: return null
            if (entry.containsKey(CONTENT_ENCODINGS)) {
                throw UnreadableLayout("MKV video track is compressed or encrypted (ContentEncodings)")
            }
            val number = entry[TRACK_NUMBER]?.let { Ebml.uint(head, it.dataStart, it.length) }
                ?: throw UnreadableLayout("MKV video track has no number")
            val codecId = entry[Ebml.CODEC_ID]?.let {
                String(
                    head,
                    it.dataStart,
                    it.length,
                    Charsets.US_ASCII
                )
            }.orEmpty()
            val private = entry[Ebml.CODEC_PRIVATE]?.let { head.copyOfRange(it.dataStart, it.dataEnd) }
            val picture = entry[Ebml.VIDEO]?.let { Ebml.fields(head, it) }.orEmpty()
            val width = picture[Ebml.PIXEL_WIDTH]?.let { Ebml.uint(head, it.dataStart, it.length).toInt() } ?: 0
            val height = picture[Ebml.PIXEL_HEIGHT]?.let { Ebml.uint(head, it.dataStart, it.length).toInt() } ?: 0
            fun configured(
                type: String,
                config: String,
                codecs: (ByteArray) -> String?
            ): Triple<String, ByteArray, String?> {
                val record = private ?: throw UnreadableLayout("MKV video track $codecId has no CodecPrivate")
                return Triple(type, Boxes.box(config, record), codecs(record))
            }
            val (entryType, configBox, codecs) = when (codecId) {
                "V_MPEGH/ISO/HEVC" -> configured("hev1", "hvcC") { CodecStrings.hevc("hev1", it) }
                "V_MPEG4/ISO/AVC" -> configured("avc1", "avcC", CodecStrings::avc)
                "V_AV1" -> configured("av01", "av1C", CodecStrings::av1)
                "V_VP9" -> vp9Config(head, picture, width, height).let {
                    Triple("vp09", it, CodecStrings.vp9(it.copyOfRange(BOX_HEADER, it.size)))
                }
                else -> throw UnreadableLayout("MKV video codec $codecId is not one Totum remuxes for a TV")
            }
            Diag.log(
                "cast",
                "dewidebug MKV video track $number is $codecId ${width}x$height, " +
                    "sample entry $entryType, codecs=$codecs",
            )
            return VideoTrack(
                number = number,
                codecs = codecs ?: throw UnreadableLayout("MKV $codecId CodecPrivate is too short"),
                width = width,
                height = height,
                sampleEntry = Fmp4.visualEntry(entryType, width, height, configBox),
                defaultDurationNs = entry[DEFAULT_DURATION]?.let { Ebml.uint(head, it.dataStart, it.length) },
            )
        }

        private fun soundTrack(head: ByteArray, tracks: Ebml.Element): String? {
            fun number(at: Ebml.Element?): Long? = at?.let { Ebml.uint(head, it.dataStart, it.length) }
            val sounds = Ebml.children(head, tracks.dataStart, tracks.dataEnd)
                .filter { it.id == Ebml.TRACK_ENTRY }
                .map { Ebml.fields(head, it) }
                .filter { number(it[TRACK_TYPE]) == TYPE_SOUND }
                .toList()
            val heard = sounds.firstOrNull { number(it[FLAG_DEFAULT]) != 0L } ?: sounds.firstOrNull()
            return heard?.get(Ebml.CODEC_ID)
                ?.let { String(head, it.dataStart, it.length, Charsets.US_ASCII).trimEnd('\u0000') }
                ?.let(Sounds::ofMatroska)
        }

        private fun vp9Config(head: ByteArray, picture: Map<Long, Ebml.Element>, width: Int, height: Int): ByteArray {
            val colour = picture[COLOUR]?.let { Ebml.fields(head, it) }.orEmpty()
            fun number(id: Long) = colour[id]?.let { Ebml.uint(head, it.dataStart, it.length).toInt() }
            val depth = number(BITS_PER_CHANNEL)?.takeIf { it > 0 } ?: VP9_DEFAULT_DEPTH
            val horizontal = number(CHROMA_HORIZONTAL) ?: 1
            val vertical = number(CHROMA_VERTICAL) ?: 1
            val subsampling = when {
                horizontal == 1 && vertical == 1 -> VP9_CHROMA_420
                horizontal == 1 -> VP9_CHROMA_422
                else -> VP9_CHROMA_444
            }
            val profile = (if (depth > VP9_DEFAULT_DEPTH) 2 else 0) + (if (subsampling == VP9_CHROMA_420) 0 else 1)
            val fullRange = if (number(COLOUR_RANGE) == RANGE_FULL) 1 else 0
            val level = (VP9_LEVELS.firstOrNull { width.toLong() * height <= it.first } ?: VP9_LEVELS.last()).second
            Diag.log(
                "cast",
                "dewidebug VP9 WebM has no CodecPrivate, so its vpcC is built: profile=$profile level=$level " +
                    "bitDepth=$depth chroma=$subsampling fullRange=$fullRange colourElement=${colour.isNotEmpty()}",
            )
            return Boxes.full(
                "vpcC",
                1,
                0,
                byteArrayOf(
                    profile.toByte(),
                    level.toByte(),
                    ((depth shl 4) or (subsampling shl 1) or fullRange).toByte(),
                    (number(COLOUR_PRIMARIES) ?: UNSPECIFIED).toByte(),
                    (number(COLOUR_TRANSFER) ?: UNSPECIFIED).toByte(),
                    (number(COLOUR_MATRIX) ?: UNSPECIFIED).toByte(),
                ) + u16(0),
            )
        }

        private fun readCues(read: RangeReader, at: Long, segmentStart: Long, track: Long, scale: Long): List<Cue> {
            val top = read.read(ByteSpan(at, at + CUE_HEAD - 1))
            val id = Ebml.id(top, 0)
            if (id.value != Ebml.CUES) throw UnreadableLayout("MKV seek head points at ${id.value}, not Cues")
            val size = Ebml.size(top, id.next)
            val body = read.read(ByteSpan(at + size.next, at + size.next + size.value - 1))
            return Ebml.children(body, 0, body.size).filter { it.id == CUE_POINT }.mapNotNull { point ->
                val fields = Ebml.fields(body, point)
                val time = fields[CUE_TIME]?.let { Ebml.uint(body, it.dataStart, it.length) } ?: return@mapNotNull null
                val position = Ebml.children(body, point.dataStart, point.dataEnd)
                    .filter { it.id == CUE_TRACK_POSITIONS }
                    .map { Ebml.fields(body, it) }
                    .firstOrNull { f -> f[CUE_TRACK]?.let { Ebml.uint(body, it.dataStart, it.length) } == track }
                    ?.get(CUE_CLUSTER_POSITION)
                    ?.let { Ebml.uint(body, it.dataStart, it.length) }
                    ?: return@mapNotNull null
                Cue(time * scale / NANOS_PER_MS, segmentStart + position)
            }.distinctBy { it.offset }.sortedBy { it.offset }.toList()
        }

        private const val INFO = 0x1549A966L
        private const val TIMECODE_SCALE = 0x2AD7B1L
        private const val DURATION = 0x4489L
        private const val TRACK_NUMBER = 0xD7L
        private const val TRACK_TYPE = 0x83L
        private const val TYPE_VIDEO = 1L
        private const val TYPE_SOUND = 2L
        private const val FLAG_DEFAULT = 0x88L
        private const val DEFAULT_DURATION = 0x23E383L
        private const val CONTENT_ENCODINGS = 0x6D80L
        private const val COLOUR = 0x55B0L
        private const val COLOUR_MATRIX = 0x55B1L
        private const val BITS_PER_CHANNEL = 0x55B2L
        private const val CHROMA_HORIZONTAL = 0x55B3L
        private const val CHROMA_VERTICAL = 0x55B4L
        private const val COLOUR_RANGE = 0x55B9L
        private const val COLOUR_TRANSFER = 0x55BAL
        private const val COLOUR_PRIMARIES = 0x55BBL
        private const val RANGE_FULL = 2
        private const val UNSPECIFIED = 2
        private const val VP9_DEFAULT_DEPTH = 8
        private const val VP9_CHROMA_420 = 0
        private const val VP9_CHROMA_422 = 2
        private const val VP9_CHROMA_444 = 3
        private const val BOX_HEADER = 8
        private val VP9_LEVELS = listOf(
            36_864L to 10,
            73_728L to 11,
            122_880L to 20,
            245_760L to 21,
            552_960L to 30,
            983_040L to 31,
            2_228_224L to 40,
            8_912_896L to 50,
            35_651_584L to 60,
        )
        private const val CUE_POINT = 0xBBL
        private const val CUE_TIME = 0xB3L
        private const val CUE_TRACK_POSITIONS = 0xB7L
        private const val CUE_TRACK = 0xF7L
        private const val CUE_CLUSTER_POSITION = 0xF1L
    }
}

internal class VideoFrame(val ptsMs: Long, val key: Boolean, val bytes: ByteArray)

internal object Clusters {

    fun frames(bytes: ByteArray, track: Long, scaleNs: Long): List<VideoFrame> {
        val out = ArrayList<VideoFrame>()
        var clusterTime = 0L
        var at = 0
        while (at < bytes.size) {
            val id = runCatching { Ebml.id(bytes, at) }.getOrNull() ?: break
            val size = runCatching { Ebml.size(bytes, id.next) }.getOrNull() ?: break
            val end = if (size.unknown) bytes.size else (size.next + size.value).toInt().coerceAtMost(bytes.size)
            when (id.value) {
                Ebml.CLUSTER -> {
                    at = size.next
                    continue
                }
                CLUSTER_TIMECODE -> clusterTime = Ebml.uint(bytes, size.next, end - size.next)
                SIMPLE_BLOCK -> block(bytes, size.next, end, track, clusterTime, scaleNs, null)?.let(out::add)
                BLOCK_GROUP -> group(bytes, size.next, end, track, clusterTime, scaleNs)?.let(out::add)
            }
            at = end
        }
        return out
    }

    private fun group(
        bytes: ByteArray,
        from: Int,
        to: Int,
        track: Long,
        clusterTime: Long,
        scaleNs: Long,
    ): VideoFrame? {
        val fields = Ebml.children(bytes, from, to).toList()
        val block = fields.firstOrNull { it.id == BLOCK } ?: return null
        val referenced = fields.any { it.id == REFERENCE_BLOCK }
        return block(bytes, block.dataStart, block.dataEnd, track, clusterTime, scaleNs, !referenced)
    }

    private fun block(
        bytes: ByteArray,
        from: Int,
        to: Int,
        track: Long,
        clusterTime: Long,
        scaleNs: Long,
        keyFromGroup: Boolean?,
    ): VideoFrame? {
        val number = Ebml.size(bytes, from)
        if (number.value != track) return null
        val relative = ((bytes[number.next].toInt() shl 8) or (bytes[number.next + 1].toInt() and 0xFF)).toShort()
        val flags = bytes[number.next + 2].toInt() and 0xFF
        if ((flags shr 1) and 0x3 != 0) throw UnreadableLayout("MKV video blocks are laced")
        val pts = (clusterTime + relative) * scaleNs / 1_000_000L
        val key = keyFromGroup ?: (flags and 0x80 != 0)
        return VideoFrame(pts, key, bytes.copyOfRange(number.next + 3, to))
    }

    private const val CLUSTER_TIMECODE = 0xE7L
    private const val SIMPLE_BLOCK = 0xA3L
    private const val BLOCK_GROUP = 0xA0L
    private const val BLOCK = 0xA1L
    private const val REFERENCE_BLOCK = 0xFBL
}

internal object Fmp4 {

    fun init(handler: String, timescale: Long, sampleEntry: ByteArray, width: Int, height: Int): ByteArray =
        Boxes.concat(
            Boxes.box("ftyp", ascii("iso6") + u32(0) + ascii("iso6") + ascii("mp41") + ascii("dash")),
            Boxes.box("moov", moov(handler, timescale, sampleEntry, width, height)),
        )

    fun visualEntry(type: String, width: Int, height: Int, config: ByteArray): ByteArray = Boxes.box(
        type,
        ByteArray(6) + u16(1) + ByteArray(16) + u16(width) + u16(height) + u32(RESOLUTION_72_DPI) +
            u32(RESOLUTION_72_DPI) + u32(0) + u16(1) + ByteArray(32) + u16(DEPTH_COLOUR) + u16(0xFFFF) + config,
    )

    fun videoSegment(sequence: Int, frames: List<VideoFrame>, frameMs: Long, clock: FrameClock): ByteArray {
        val pts = frames.map { clock.ticks(it.ptsMs) }
        val dts = pts.sorted()
        val entries = ByteArrayOutputStream()
        frames.forEachIndexed { i, frame ->
            val duration = if (i + 1 < dts.size) dts[i + 1] - dts[i] else clock.frameTicks(frameMs)
            entries.write(u32(duration.coerceAtLeast(1)))
            entries.write(u32(frame.bytes.size.toLong()))
            entries.write(u32(if (frame.key) KEY_SAMPLE else DEPENDENT_SAMPLE))
            entries.write(u32((pts[i] - dts[i]) and 0xFFFFFFFFL))
        }
        val tfhd = Boxes.full("tfhd", 0, TFHD_DEFAULT_BASE_IS_MOOF, u32(TRACK_ID))
        val tfdt = Boxes.full("tfdt", 1, 0, u64(dts.first()))
        val mfhd = Boxes.full("mfhd", 0, 0, u32(sequence.toLong()))
        val trunLength = 8 + 4 + 4 + 4 + entries.size()
        val moofLength = 8 + mfhd.size + 8 + tfhd.size + tfdt.size + trunLength
        val trun = Boxes.full(
            "trun",
            1,
            VIDEO_TRUN_FLAGS,
            u32(frames.size.toLong()) + u32(moofLength + 8L) + entries.toByteArray(),
        )
        val moof = Boxes.box("moof", mfhd + Boxes.box("traf", tfhd + tfdt + trun))
        check(moof.size == moofLength) { "moof is ${moof.size} bytes, expected $moofLength" }
        val payload = frames.sumOf { it.bytes.size }
        val out = ByteArray(moof.size + 8 + payload)
        moof.copyInto(out)
        (u32(8L + payload) + ascii("mdat")).copyInto(out, moof.size)
        var at = moof.size + 8
        frames.forEach { frame ->
            frame.bytes.copyInto(out, at)
            at += frame.bytes.size
        }
        return out
    }

    private fun moov(handler: String, timescale: Long, sampleEntry: ByteArray, width: Int, height: Int): ByteArray {
        val mvhd = Boxes.full(
            "mvhd",
            0,
            0,
            u32(0) + u32(0) + u32(MOVIE_TIMESCALE) + u32(0) + u32(0x00010000) + u16(0x0100) + ByteArray(10) +
                MATRIX + ByteArray(24) + u32(TRACK_ID + 1),
        )
        val tkhd = Boxes.full(
            "tkhd",
            0,
            TKHD_ENABLED_IN_MOVIE,
            u32(0) + u32(0) + u32(TRACK_ID) + u32(0) + u32(0) + ByteArray(8) + u16(0) + u16(0) +
                u16(if (handler == "soun") 0x0100 else 0) + u16(0) + MATRIX + u32(width.toLong() shl 16) +
                u32(height.toLong() shl 16),
        )
        val mdhd = Boxes.full("mdhd", 0, 0, u32(0) + u32(0) + u32(timescale) + u32(0) + u16(LANGUAGE_UND) + u16(0))
        val hdlr = Boxes.full("hdlr", 0, 0, u32(0) + ascii(handler) + ByteArray(12) + ascii("Totum") + byteArrayOf(0))
        val dinf = Boxes.box("dinf", Boxes.full("dref", 0, 0, u32(1) + Boxes.full("url ", 0, 1, ByteArray(0))))
        val stbl = Boxes.box(
            "stbl",
            Boxes.full("stsd", 0, 0, u32(1) + sampleEntry) +
                Boxes.full("stts", 0, 0, u32(0)) +
                Boxes.full("stsc", 0, 0, u32(0)) +
                Boxes.full("stsz", 0, 0, u32(0) + u32(0)) +
                Boxes.full("stco", 0, 0, u32(0)),
        )
        val header = if (handler == "soun") {
            Boxes.full("smhd", 0, 0, u16(0) + u16(0))
        } else {
            Boxes.full("vmhd", 0, 1, ByteArray(8))
        }
        val minf = Boxes.box("minf", header + dinf + stbl)
        val trak = Boxes.box("trak", tkhd + Boxes.box("mdia", mdhd + hdlr + minf))
        val mvex = Boxes.box("mvex", Boxes.full("trex", 0, 0, u32(TRACK_ID) + u32(1) + u32(0) + u32(0) + u32(0)))
        return mvhd + trak + mvex
    }

    private val MATRIX = listOf(0x00010000L, 0, 0, 0, 0x00010000L, 0, 0, 0, 0x40000000L)
        .map(::u32).reduce(ByteArray::plus)
    const val TRACK_ID = 1L
    private const val MOVIE_TIMESCALE = 1000L
    private const val LANGUAGE_UND = 0x55C4
    private const val TKHD_ENABLED_IN_MOVIE = 0x3
    const val TFHD_DEFAULT_BASE_IS_MOOF = 0x020000
    private const val VIDEO_TRUN_FLAGS = 0x000001 or 0x000100 or 0x000200 or 0x000400 or 0x000800
    private const val KEY_SAMPLE = 0x02000000L
    private const val DEPENDENT_SAMPLE = 0x01010000L
    private const val RESOLUTION_72_DPI = 0x00480000L
    private const val DEPTH_COLOUR = 0x0018
}
