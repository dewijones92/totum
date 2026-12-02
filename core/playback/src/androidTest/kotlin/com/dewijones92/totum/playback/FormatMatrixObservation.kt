package com.dewijones92.totum.playback

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil

@UnstableApi
@Suppress("LongParameterList")
internal class SeenTrack(
    val type: String,
    val mime: String?,
    val codecs: String?,
    val channels: Int,
    val sampleRate: Int,
    val width: Int,
    val height: Int,
    val frameRate: Float,
    val language: String?,
    val label: String?,
    val selected: Boolean,
    val support: String,
    val decodersOnDevice: List<String>,
)

@UnstableApi
internal class FormatMatrixObservation : Player.Listener, AnalyticsListener {
    private val lock = Any()
    private val errors = ArrayList<String>()
    private val events = ArrayList<String>()

    @Volatile var tracks: List<SeenTrack> = emptyList()

    @Volatile var videoDecoder: String? = null

    @Volatile var audioDecoder: String? = null

    @Volatile var videoFormatFrameRate: Float = Format.NO_VALUE.toFloat()

    @Volatile var firstFrameAtMs: Long = -1

    @Volatile var audioAdvancedAtMs: Long = -1

    @Volatile var readyAtMs: Long = -1

    @Volatile var cueGroups: Int = 0

    @Volatile var cueKind: String? = null

    @Volatile var droppedFrames: Long = 0

    @Volatile var videoWidth: Int = 0

    @Volatile var videoHeight: Int = 0

    @Volatile var errorCode: String? = null

    @Volatile var startedAtMs: Long = System.currentTimeMillis()

    private fun sinceStart() = System.currentTimeMillis() - startedAtMs

    fun errorLines(): List<String> = synchronized(lock) { errors.toList() }

    fun eventLines(): List<String> = synchronized(lock) { events.toList() }

    private fun note(line: String) {
        synchronized(lock) { events.add("+${sinceStart()}ms $line") }
    }

    private fun fail(line: String) {
        synchronized(lock) {
            errors.add("+${sinceStart()}ms $line")
            events.add("+${sinceStart()}ms ERROR $line")
        }
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        note("state ${stateName(playbackState)}")
        if (playbackState == Player.STATE_READY && readyAtMs < 0) readyAtMs = sinceStart()
    }

    override fun onPlayerError(error: PlaybackException) {
        errorCode = error.errorCodeName
        fail("${error.errorCodeName}: ${chain(error)}")
    }

    override fun onTracksChanged(tracks: Tracks) {
        this.tracks = tracks.groups.flatMap { group ->
            (0 until group.length).map { i -> seen(group, i) }
        }
        val listed = this.tracks.joinToString { "${it.type}:${it.mime}${if (it.selected) "*" else ""}=${it.support}" }
        note("tracks $listed")
    }

    override fun onCues(cueGroup: CueGroup) {
        if (cueGroup.cues.isEmpty()) return
        cueGroups++
        cueKind = if (cueGroup.cues.any { it.bitmap != null }) "bitmap" else "text"
    }

    override fun onVideoDecoderInitialized(
        eventTime: AnalyticsListener.EventTime,
        decoderName: String,
        initializedTimestampMs: Long,
        initializationDurationMs: Long,
    ) {
        videoDecoder = decoderName
        note("video decoder $decoderName")
    }

    override fun onAudioDecoderInitialized(
        eventTime: AnalyticsListener.EventTime,
        decoderName: String,
        initializedTimestampMs: Long,
        initializationDurationMs: Long,
    ) {
        audioDecoder = decoderName
        note("audio decoder $decoderName")
    }

    override fun onVideoInputFormatChanged(
        eventTime: AnalyticsListener.EventTime,
        format: Format,
        decoderReuseEvaluation: DecoderReuseEvaluation?,
    ) {
        videoFormatFrameRate = format.frameRate
        val size = "${format.width}x${format.height}"
        note("video format ${format.sampleMimeType} ${format.codecs} $size fps=${format.frameRate}")
    }

    override fun onVideoSizeChanged(
        eventTime: AnalyticsListener.EventTime,
        videoSize: androidx.media3.common.VideoSize,
    ) {
        videoWidth = videoSize.width
        videoHeight = videoSize.height
    }

    override fun onRenderedFirstFrame(eventTime: AnalyticsListener.EventTime, output: Any, renderTimeMs: Long) {
        if (firstFrameAtMs < 0) firstFrameAtMs = sinceStart()
        note("first frame")
    }

    override fun onAudioPositionAdvancing(eventTime: AnalyticsListener.EventTime, playoutStartSystemTimeMs: Long) {
        if (audioAdvancedAtMs < 0) audioAdvancedAtMs = sinceStart()
        note("audio position advancing")
    }

    override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
        this.droppedFrames += droppedFrames
    }

    override fun onVideoCodecError(eventTime: AnalyticsListener.EventTime, videoCodecError: Exception) =
        fail("video codec error: ${chain(videoCodecError)}")

    override fun onAudioCodecError(eventTime: AnalyticsListener.EventTime, audioCodecError: Exception) =
        fail("audio codec error: ${chain(audioCodecError)}")

    override fun onAudioSinkError(eventTime: AnalyticsListener.EventTime, audioSinkError: Exception) =
        fail("audio sink error: ${chain(audioSinkError)}")

    private fun seen(group: Tracks.Group, i: Int): SeenTrack {
        val format = group.getTrackFormat(i)
        val mime = format.sampleMimeType
        return SeenTrack(
            type = typeName(group.type),
            mime = mime,
            codecs = format.codecs,
            channels = format.channelCount,
            sampleRate = format.sampleRate,
            width = format.width,
            height = format.height,
            frameRate = format.frameRate,
            language = format.language,
            label = format.label,
            selected = group.isTrackSelected(i),
            support = supportName(group.getTrackSupport(i)),
            decodersOnDevice = decodersFor(mime),
        )
    }

    companion object {
        fun decodersFor(mime: String?): List<String> {
            if (mime == null || !(mime.startsWith("audio/") || mime.startsWith("video/"))) return emptyList()
            return try {
                MediaCodecUtil.getDecoderInfos(mime, false, false).map { it.name }
            } catch (e: MediaCodecUtil.DecoderQueryException) {
                listOf("query failed: ${e.message}")
            }
        }

        fun chain(error: Throwable): String = generateSequence(error) { it.cause }
            .take(CHAIN_LIMIT)
            .joinToString(" <- ") { "${it.javaClass.simpleName}: ${it.message.orEmpty().take(MESSAGE_LIMIT)}" }

        fun stateName(state: Int): String = when (state) {
            Player.STATE_IDLE -> "IDLE"
            Player.STATE_BUFFERING -> "BUFFERING"
            Player.STATE_READY -> "READY"
            Player.STATE_ENDED -> "ENDED"
            else -> "state $state"
        }

        fun typeName(type: Int): String = when (type) {
            C.TRACK_TYPE_VIDEO -> "video"
            C.TRACK_TYPE_AUDIO -> "audio"
            C.TRACK_TYPE_TEXT -> "text"
            C.TRACK_TYPE_METADATA -> "metadata"
            C.TRACK_TYPE_IMAGE -> "image"
            else -> "type $type"
        }

        fun supportName(support: Int): String = when (support) {
            C.FORMAT_HANDLED -> "HANDLED"
            C.FORMAT_EXCEEDS_CAPABILITIES -> "EXCEEDS_CAPABILITIES"
            C.FORMAT_UNSUPPORTED_DRM -> "UNSUPPORTED_DRM"
            C.FORMAT_UNSUPPORTED_SUBTYPE -> "UNSUPPORTED_SUBTYPE"
            C.FORMAT_UNSUPPORTED_TYPE -> "UNSUPPORTED_TYPE"
            else -> "support $support"
        }

        private const val CHAIN_LIMIT = 6
        private const val MESSAGE_LIMIT = 300
    }
}
