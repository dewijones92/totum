package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import java.io.File
import java.util.concurrent.TimeUnit

public object EmbeddedSubtitles {

    internal data class Stream(val index: Int, val codec: String, val language: String)

    internal data class Kept(val file: File, val language: String)

    private const val DIR = "embedded-subs"
    private const val DONE = "done"
    private const val CODEC_FIELD = 1
    private const val LANGUAGE_FIELD = 2
    private val TIME_COMMA = Regex("""(\d{2}:\d{2}:\d{2}),(\d{3})""")

    public fun supports(file: File): Boolean =
        file.extension.equals("mkv", ignoreCase = true) || file.extension.equals("media", ignoreCase = true)

    public fun isDone(tools: MediaTools, source: File): Boolean = File(dirFor(tools, source), DONE).exists()

    internal fun kept(tools: MediaTools, source: File): List<Kept> {
        val dir = dirFor(tools, source)
        if (!File(dir, DONE).exists()) return emptyList()
        return dir.listFiles { file -> file.extension == "vtt" }.orEmpty()
            .sortedWith(
                compareBy<File>(
                    { it.nameWithoutExtension.substringBefore('-').toIntOrNull() ?: Int.MAX_VALUE },
                    { it.name },
                ),
            )
            .map { Kept(it, it.nameWithoutExtension.substringAfter('-', UNKNOWN_LANG)) }
    }

    public fun prepare(tools: MediaTools, source: File): Int = synchronized(lockFor(source)) {
        runCatching { prepareNow(tools, source) }.getOrElse {
            Diag.warn(
                "subtitles",
                "dewidebug saving ${source.name}'s own subtitles failed; it is tried again next time",
                it,
            )
            0
        }
    }

    private fun prepareNow(tools: MediaTools, source: File): Int {
        if (isDone(tools, source)) return kept(tools, source).size
        val ffprobe = tools.ffprobe?.takeIf { it.exists() }
        val ffmpeg = tools.ffmpeg?.takeIf { it.exists() }
        if (ffprobe == null || ffmpeg == null) {
            Diag.warn(
                "subtitles",
                "dewidebug no bundled ffmpeg/ffprobe, so ${source.name}'s own subtitles cannot be saved for the TV",
            )
            return 0
        }
        val started = System.currentTimeMillis()
        val probed = runSubtitleCommand(
            listOf(
                ffprobe.absolutePath, "-v", "error", "-select_streams", "s",
                "-show_entries", "stream=index,codec_name:stream_tags=language", "-of", "csv=p=0", source.absolutePath,
            ),
        ) ?: return 0
        val probeMs = System.currentTimeMillis() - started
        val streams = streamsOf(probed)
        val dir = dirFor(tools, source).apply {
            deleteRecursively()
            mkdirs()
        }
        val targets = streams.mapNotNull { targetFor(it, dir) }
        val skipped = streams.filter { it.codec !in SUPPORTED_FORMATS }.joinToString { "${it.codec} ${it.language}" }
        if (targets.isEmpty()) {
            File(dir, DONE).writeText("0")
            Diag.log(
                "subtitles",
                "dewidebug ${source.name}: 0 of its ${streams.size} subtitle track(s) saved for the TV " +
                    "in ${System.currentTimeMillis() - started}ms " +
                    "[mode=none probeMs=$probeMs bytes=${source.length()}]" +
                    skipped.takeIf { it.isNotEmpty() }?.let { "; not text Totum converts: $it" }.orEmpty(),
            )
            return 0
        }
        val codecs = targets.groupingBy { it.stream.codec }.eachCount().entries.joinToString { "${it.key}=${it.value}" }
        Diag.log(
            "subtitles",
            "dewidebug ${source.name}: extracting ${targets.size} of ${streams.size} subtitle track(s) " +
                "in one pass [bytes=${source.length()} codecs=$codecs]",
        )
        val extractStarted = System.currentTimeMillis()
        val (saved, mode) = extractAll(ffmpeg, source, targets, extractStarted)
        val extractMs = System.currentTimeMillis() - extractStarted
        if (saved.isEmpty()) {
            Diag.warn(
                "subtitles",
                "dewidebug ${source.name}: 0 of ${targets.size} extractable subtitle track(s) saved " +
                    "in ${System.currentTimeMillis() - started}ms " +
                    "[mode=$mode probeMs=$probeMs extractMs=$extractMs bytes=${source.length()}]; " +
                    "not marking done so it is tried again",
            )
            return 0
        }
        File(dir, DONE).writeText(saved.size.toString())
        Diag.log(
            "subtitles",
            "dewidebug ${source.name}: ${saved.size} of its ${streams.size} subtitle track(s) saved for the TV " +
                "in ${System.currentTimeMillis() - started}ms " +
                "[mode=$mode probeMs=$probeMs extractMs=$extractMs bytes=${source.length()} " +
                "extractable=${targets.size} saved=${saved.size}]" +
                skipped.takeIf { it.isNotEmpty() }?.let { "; not text Totum converts: $it" }.orEmpty(),
        )
        return saved.size
    }

    private fun extractAll(
        ffmpeg: File,
        source: File,
        targets: List<TrackTarget>,
        extractStarted: Long,
    ): Pair<List<File>, String> {
        if (runSubtitleCommand(extractCommand(ffmpeg, source, targets)) != null) {
            return targets.mapNotNull(::finalizeTrack) to "single-pass"
        }
        targets.forEach { it.raw.delete() }
        if (targets.size == 1) return emptyList<File>() to "single-pass"
        Diag.warn(
            "subtitles",
            "dewidebug ${source.name}: single-pass extraction of ${targets.size} track(s) failed " +
                "after ${System.currentTimeMillis() - extractStarted}ms; falling back to per-track extraction",
        )
        val saved = targets.mapNotNull { target ->
            runSubtitleCommand(extractCommand(ffmpeg, source, listOf(target)))?.let { finalizeTrack(target) }
                ?: run {
                    target.raw.delete()
                    null
                }
        }
        return saved to "per-track-fallback"
    }

    internal fun streamsOf(listing: String): List<Stream> = listing.lines().mapNotNull { line ->
        val fields = line.trim().split(',')
        val index = fields.firstOrNull()?.toIntOrNull() ?: return@mapNotNull null
        Stream(
            index,
            fields.getOrNull(CODEC_FIELD).orEmpty(),
            fields.getOrNull(LANGUAGE_FIELD)?.ifBlank { null } ?: UNKNOWN_LANG,
        )
    }

    internal fun srtToVtt(srt: String): String =
        "WEBVTT\n\n" + srt.replace("\r\n", "\n").replace(TIME_COMMA, "$1.$2").trimStart(BYTE_ORDER_MARK)

    private fun dirFor(tools: MediaTools, source: File): File =
        File(File(tools.keepDir, DIR), "${source.name}-${source.length()}")

    private val locks = java.util.concurrent.ConcurrentHashMap<String, Any>()

    private fun lockFor(source: File): Any = locks.getOrPut(source.absolutePath) { Any() }
}

private data class TrackTarget(
    val stream: EmbeddedSubtitles.Stream,
    val format: String,
    val raw: File,
    val vtt: File,
)

private const val TIMEOUT_MIN = 10L
private const val UNKNOWN_LANG = "und"
private const val LOG_CHARS = 300
private const val BYTE_ORDER_MARK = '\uFEFF'
private val SUPPORTED_FORMATS = mapOf("subrip" to "srt", "webvtt" to "webvtt")
private val UNSAFE_LANG = Regex("""[^a-zA-Z0-9_-]""")

private fun targetFor(stream: EmbeddedSubtitles.Stream, dir: File): TrackTarget? {
    val format = SUPPORTED_FORMATS[stream.codec] ?: return null
    val safeLang = stream.language.replace(UNSAFE_LANG, "").ifBlank { UNKNOWN_LANG }
    return TrackTarget(
        stream = stream,
        format = format,
        raw = File(dir, "${stream.index}.$format"),
        vtt = File(dir, "${stream.index}-$safeLang.vtt"),
    )
}

private fun finalizeTrack(target: TrackTarget): File? {
    if (!target.raw.isFile) return null
    val text = target.raw.readText()
    val vttText = if (target.format == "srt") {
        EmbeddedSubtitles.srtToVtt(text)
    } else if (text.trimStart(BYTE_ORDER_MARK).startsWith("WEBVTT")) {
        text
    } else {
        "WEBVTT\n\n$text"
    }
    target.vtt.writeText(vttText)
    target.raw.delete()
    return target.vtt
}

private fun extractCommand(ffmpeg: File, source: File, targets: List<TrackTarget>): List<String> = buildList {
    add(ffmpeg.absolutePath)
    add("-nostdin")
    add("-v")
    add("error")
    add("-y")
    add("-vn")
    add("-an")
    add("-i")
    add(source.absolutePath)
    targets.forEach { target ->
        add("-map")
        add("0:${target.stream.index}")
        add("-c")
        add("copy")
        add("-f")
        add(target.format)
        add(target.raw.absolutePath)
    }
}

private fun runSubtitleCommand(command: List<String>): String? {
    val process = ProcessBuilder(command).redirectErrorStream(true).start()
    val output = StringBuilder()
    val reader = Thread {
        process.inputStream.bufferedReader().useLines { lines ->
            lines.forEach { output.appendLine(it) }
        }
    }
    reader.start()
    val finished = process.waitFor(TIMEOUT_MIN, TimeUnit.MINUTES)
    if (!finished) process.destroyForcibly()
    reader.join()
    return output.toString().takeIf { finished && process.exitValue() == 0 }.also {
        if (it == null) {
            val why = if (!finished) "timed out after ${TIMEOUT_MIN}m" else "exit=${process.exitValue()}"
            Diag.warn(
                "subtitles",
                "dewidebug ${command.first().substringAfterLast('/')} failed ($why): ${output.take(LOG_CHARS)}",
            )
        }
    }
}
