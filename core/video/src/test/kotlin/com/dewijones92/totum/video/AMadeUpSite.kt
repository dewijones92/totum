package com.dewijones92.totum.video

import com.dewijones92.totum.common.Carries
import com.dewijones92.totum.common.FetchedFormat
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.OfferedFormats
import com.dewijones92.totum.ytdlp.DownloadEvent
import com.dewijones92.totum.ytdlp.DownloadRequest
import com.dewijones92.totum.ytdlp.ExtractionResult
import com.dewijones92.totum.ytdlp.MediaFormat
import com.dewijones92.totum.ytdlp.MediaMetadata
import com.dewijones92.totum.ytdlp.YtDlpEngine
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong

/**
 * A yt-dlp that offers [offered] and picks from them as the real one does: the alternatives of the selector in order,
 * and nothing at all when none of them fits. Its files weigh what [FetchedFormat.sizeBytes] says, though none is
 * written.
 */
internal class AMadeUpSite(
    private val offered: List<FetchedFormat>,
    private val signedInSound: HttpUrl? = null,
    private val saysTheSize: Boolean = true,
    private val heedsTheSelector: Boolean = true,
) : YtDlpEngine by FakeYtDlpEngine() {

    val selectors = CopyOnWriteArrayList<String>()
    val fetched = CopyOnWriteArrayList<FetchedFormat>()
    val sent = AtomicLong()

    override suspend fun extract(url: HttpUrl): ExtractionResult = ExtractionResult.Success(
        MediaMetadata(
            id = "made-up",
            title = "A made-up talk",
            uploader = null,
            durationSeconds = null,
            thumbnailUrl = null,
            formats = listOfNotNull(
                MediaFormat("18", "mp4", 640, 360, true, true, null, "https://x.test/v", "avc1", "mp4a"),
                signedInSound?.let {
                    MediaFormat("251", "webm", null, null, false, true, null, it.value, null, "opus")
                },
            ),
        ),
    )

    override fun download(request: DownloadRequest): Flow<DownloadEvent> = flow {
        val selector = requireNotNull(request.formatId) { "yt-dlp's own default is the best film there is" }
        selectors += selector
        emit(DownloadEvent.Started(request.url))
        val kinds = offered.map { it.carries }
        val counts = OfferedFormats(
            sounds = kinds.count { it == Carries.SOUND },
            films = kinds.count { it == Carries.FILM },
            pictures = kinds.count { it == Carries.PICTURE },
        )
        val picked = if (heedsTheSelector) chosenBy(selector) else offered.maxBy { it.sizeBytes ?: 0 }
        if (picked == null) {
            val why = ExtractionResult.Failure.Extractor("Requested format is not available")
            return@flow emit(DownloadEvent.Failed(why, noneFitted = counts))
        }
        emit(DownloadEvent.Chosen(if (saysTheSize) picked else picked.copy(sizeBytes = null), counts))
        val size = checkNotNull(picked.sizeBytes)
        val part = request.targetDirectory.resolve("made-up.${picked.id}.part").apply { writeBytes(ByteArray(9)) }
        var here = 0L
        while (here < size) {
            here = minOf(here + STEP, size)
            sent.addAndGet(STEP)
            emit(DownloadEvent.Progress(here, size.takeIf { saysTheSize }, etaSeconds = null))
            delay(STEP_MS)
        }
        fetched += picked
        val file = request.targetDirectory.resolve("made-up.${picked.id}")
        check(part.renameTo(file))
        emit(DownloadEvent.Completed(file))
    }

    private fun chosenBy(selector: String): FetchedFormat? =
        selector.split('/').firstNotNullOfOrNull { alternative ->
            val fitting = offered.filter { it.fits(alternative) }
            if (alternative.startsWith("w")) {
                fitting.minByOrNull { it.height ?: 0 }
            } else {
                fitting.maxByOrNull { (it.height ?: 0) * 1_000 + (it.kbps ?: 0) }
            }
        }

    private fun FetchedFormat.fits(alternative: String): Boolean {
        val wanted = when (alternative.substringBefore('[')) {
            "ba" -> Carries.SOUND
            "b", "w" -> Carries.FILM
            else -> error("a sound-only download asked for $alternative")
        }
        return carries == wanted && FILTER.findAll(alternative).all { found ->
            val (field, value) = found.destructured
            when (field) {
                "height<" -> (height ?: Int.MAX_VALUE) <= value.toInt()
                "language^" -> language.orEmpty().startsWith(value)
                else -> error("no such filter: $field")
            }
        }
    }

    companion object {
        private const val STEP = 10_000_000L
        private const val STEP_MS = 3L
        private val FILTER = Regex("""\[([a-z]+[<^])=([^\]]+)]""")

        fun sound(id: String, language: String? = null, kbps: Int = 128, bytes: Long = 41_000_000) =
            FetchedFormat(
                Carries.SOUND,
                id,
                "webm",
                audioCodec = "opus",
                kbps = kbps,
                language = language,
                sizeBytes = bytes,
            )

        fun film(id: String, height: Int, bytes: Long) =
            FetchedFormat(Carries.FILM, id, "mp4", "mp4a", "avc1", height = height, sizeBytes = bytes)
    }
}
