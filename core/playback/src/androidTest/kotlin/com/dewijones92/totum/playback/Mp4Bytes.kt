package com.dewijones92.totum.playback

import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets.ISO_8859_1

/** The sound of one of our own test files: its frames, and the box that says how to decode them. */
internal class SoundFrames(val description: ByteArray, val rate: Int, val frames: List<ByteArray>) {

    companion object {
        const val SAMPLES_PER_FRAME = 1_024

        fun of(m4a: ByteArray): SoundFrames {
            val text = String(m4a, ISO_8859_1)
            val file = ByteBuffer.wrap(m4a)
            fun box(name: String) = text.lastIndexOf(name).also { check(it > 0) { "no $name box" } } - 4

            val stsd = box("stsd")
            val sizes = box("stsz")
            var at = file.getInt(box("stco") + 16)
            return SoundFrames(
                description = m4a.copyOfRange(stsd, stsd + file.getInt(stsd)),
                rate = file.getInt(box("mdhd") + 20),
                frames = List(file.getInt(sizes + 16)) { i ->
                    val size = file.getInt(sizes + 20 + 4 * i)
                    m4a.copyOfRange(at, at + size).also { at += size }
                },
            )
        }
    }
}

/** MP4 files written box by box, so that a test chooses where each part lies. */
internal object Mp4Bytes {

    enum class Chapters { NONE, SIDE_BY_SIDE, SPREAD_OUT }

    class Book(val bytes: ByteArray, val chaptersAt: List<Int>, val soundAt: Int)

    class Fragmented(val bytes: ByteArray, val firstFragmentAt: Int)

    private const val SOUND = 1
    private const val WORDS = 2
    private const val EVERY_SAMPLE_IS_A_KEYFRAME = 0x02000000
    private const val STARTS_WITH_A_KEYFRAME = 0x90000000.toInt()

    /** An m4b of [count] chapters, each playing all of [sound], with its chapter list written as [chapters] says. */
    fun book(sound: SoundFrames, count: Int, chapters: Chapters): Book {
        val titles = List(count) { i -> "Chapter ${i + 1}".toByteArray().let { short(it.size) + it } }
        val part = sound.frames.reduce { all, next -> all + next }
        val order = when (chapters) {
            Chapters.NONE -> List(count) { SOUND to it }
            Chapters.SIDE_BY_SIDE -> List(count) { WORDS to it } + List(count) { SOUND to it }
            Chapters.SPREAD_OUT -> List(count) { listOf(WORDS to it, SOUND to it) }.flatten()
        }
        fun written(from: Int): Pair<Map<Pair<Int, Int>, Int>, Int> {
            var at = from
            val places = order.associateWith { (track, i) ->
                at.also { at += if (track == WORDS) titles[i].size else part.size }
            }
            return places to at
        }

        fun head(from: Int): ByteArray {
            val places = written(from).first
            val length = sound.frames.size * SoundFrames.SAMPLES_PER_FRAME
            val soundTable = Table(
                sound.description,
                sizes = List(count) { sound.frames.map(ByteArray::size) }.flatten(),
                perChunk = sound.frames.size,
                each = SoundFrames.SAMPLES_PER_FRAME,
                chunks = List(count) { places.getValue(SOUND to it) },
            )
            val tracks = mutableListOf(
                track(SOUND, "soun", sound.rate, length * count, soundTable, chapterList = chapters != Chapters.NONE),
            )
            if (chapters != Chapters.NONE) {
                val entry = full("stsd", 0, int(1), box("text", ByteArray(6), short(1), ByteArray(43)))
                val words = Table(
                    entry,
                    sizes = titles.map { it.size },
                    perChunk = 1,
                    each = length,
                    chunks = List(count) { places.getValue(WORDS to it) },
                )
                tracks += track(WORDS, "text", sound.rate, length * count, words)
            }
            val movie = box("moov", movieHeader(sound.rate, length * count), *tracks.toTypedArray())
            return box("ftyp", "M4B ".toByteArray(), int(0), "M4B mp42isom".toByteArray()) + movie
        }

        val from = head(0).size + 8
        val (places, end) = written(from)
        val content = order.map { (track, i) -> if (track == WORDS) titles[i] else part }.toTypedArray()
        val bytes = head(from) + box("mdat", *content)
        check(bytes.size == end) { "wrote ${bytes.size} bytes, planned $end" }
        return Book(
            bytes = bytes,
            chaptersAt = order.filter { it.first == WORDS }.map { places.getValue(it) },
            soundAt = places.getValue(SOUND to 0),
        )
    }

    /** The same sound as fragments, as a streaming site sends it, with or without the index (`sidx`) up front. */
    fun fragmented(sound: SoundFrames, perFragment: Int, indexed: Boolean): Fragmented {
        val fragments = sound.frames.chunked(perFragment).mapIndexed { i, frames ->
            fragment(i, frames, startsAt = i * perFragment * SoundFrames.SAMPLES_PER_FRAME) to
                frames.size * SoundFrames.SAMPLES_PER_FRAME
        }
        val none = Table(sound.description, emptyList(), 0, 0, emptyList())
        val everySample = int(SoundFrames.SAMPLES_PER_FRAME) + int(0) + int(EVERY_SAMPLE_IS_A_KEYFRAME)
        val defaults = full("trex", 0, int(SOUND), int(1), everySample)
        val movie = box(
            "moov",
            movieHeader(sound.rate, 0),
            track(SOUND, "soun", sound.rate, 0, none),
            box("mvex", defaults),
        )
        val index = full(
            "sidx",
            0,
            int(SOUND) + int(sound.rate) + int(0) + int(0) + short(0) + short(fragments.size),
            *fragments.map { (bytes, lasts) ->
                int(bytes.size) + int(lasts) + int(STARTS_WITH_A_KEYFRAME)
            }.toTypedArray(),
        )
        val head = box("ftyp", "iso5".toByteArray(), int(0), "iso5mp41".toByteArray()) + movie +
            if (indexed) index else ByteArray(0)
        return Fragmented(fragments.fold(head) { all, (bytes, _) -> all + bytes }, head.size)
    }

    private fun fragment(number: Int, frames: List<ByteArray>, startsAt: Int): ByteArray {
        fun head(soundFrom: Int) = box(
            "moof",
            full("mfhd", 0, int(number + 1)),
            box(
                "traf",
                full("tfhd", 0x020000, int(SOUND)),
                full("tfdt", 0, int(startsAt)),
                full("trun", 0x000201, int(frames.size), int(soundFrom), *frames.map { int(it.size) }.toTypedArray()),
            ),
        )
        return head(head(0).size + 8) + box("mdat", *frames.toTypedArray())
    }

    private class Table(
        val description: ByteArray,
        val sizes: List<Int>,
        val perChunk: Int,
        val each: Int,
        val chunks: List<Int>,
    ) {
        fun written(): ByteArray = box(
            "stbl",
            description,
            if (sizes.isEmpty()) full("stts", 0, int(0)) else full("stts", 0, int(1), int(sizes.size), int(each)),
            if (sizes.isEmpty()) full("stsc", 0, int(0)) else full("stsc", 0, int(1), int(1), int(perChunk), int(1)),
            full("stsz", 0, int(0), int(sizes.size), *sizes.map(::int).toTypedArray()),
            full("stco", 0, int(chunks.size), *chunks.map(::int).toTypedArray()),
        )
    }

    private fun track(id: Int, kind: String, rate: Int, lasts: Int, table: Table, chapterList: Boolean = false) = box(
        "trak",
        full("tkhd", 7, ByteArray(8), int(id), int(0), int(lasts), ByteArray(16), MATRIX, ByteArray(8)),
        if (chapterList) box("tref", box("chap", int(WORDS))) else ByteArray(0),
        box(
            "mdia",
            full("mdhd", 0, int(0), int(0), int(rate), int(lasts), short(0x55C4), short(0)),
            full("hdlr", 0, int(0), kind.toByteArray(), ByteArray(13)),
            box("minf", table.written()),
        ),
    )

    private fun movieHeader(rate: Int, lasts: Int): ByteArray {
        val times = int(0) + int(0) + int(rate) + int(lasts)
        val speedAndVolume = int(0x00010000) + short(0x0100) + ByteArray(10)
        return full("mvhd", 0, times, speedAndVolume, MATRIX, ByteArray(24), int(WORDS + 1))
    }

    private val MATRIX = int(0x00010000) + ByteArray(12) + int(0x00010000) + ByteArray(12) + int(0x40000000)

    private fun int(value: Int): ByteArray = ByteBuffer.allocate(4).putInt(value).array()

    private fun short(value: Int): ByteArray = ByteBuffer.allocate(2).putShort(value.toShort()).array()

    private fun full(name: String, flags: Int, vararg parts: ByteArray) = box(name, int(flags), *parts)

    private fun box(name: String, vararg parts: ByteArray): ByteArray {
        val size = 8 + parts.sumOf { it.size }
        val out = ByteBuffer.allocate(size).putInt(size).put(name.toByteArray())
        parts.forEach { out.put(it) }
        return out.array()
    }
}
