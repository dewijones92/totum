package com.dewijones92.totum.playback

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import androidx.media3.common.MediaLibraryInfo
import androidx.media3.common.util.UnstableApi
import org.json.JSONArray
import org.json.JSONObject

@Suppress("LongParameterList")
internal class FileResult(
    val id: String,
    val file: String,
    val expected: JSONObject,
    val observation: FormatMatrixObservation,
    val positionMs: Long,
    val durationMs: Long,
    val seekable: Boolean,
    val seekedTo: Long,
    val seekReachedMs: Long,
    val videoFramesRendered: Int,
    val audioBuffersRendered: Int,
    val reachedPosition: Boolean,
    val timedOut: Boolean,
)

@UnstableApi
internal object FormatMatrixReport {
    const val PLAYS = "✅ plays"
    const val NO_PICTURE = "🔈 sound, no picture"
    const val NO_SOUND = "🖼️ picture, no sound"
    const val FAILS = "❌ fails"

    private val PROFILES = listOf(
        Triple(MediaFormat.MIMETYPE_VIDEO_AVC, MediaCodecInfo.CodecProfileLevel.AVCProfileHigh10, "H.264 High 10"),
        Triple(MediaFormat.MIMETYPE_VIDEO_HEVC, MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10, "HEVC Main 10"),
        Triple(MediaFormat.MIMETYPE_VIDEO_VP9, MediaCodecInfo.CodecProfileLevel.VP9Profile2, "VP9 Profile 2"),
        Triple(MediaFormat.MIMETYPE_VIDEO_AV1, MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10, "AV1 Main 10"),
        Triple(
            MediaFormat.MIMETYPE_VIDEO_MPEG4,
            MediaCodecInfo.CodecProfileLevel.MPEG4ProfileAdvancedSimple,
            "MPEG-4 ASP"
        ),
    )

    fun deviceJson(): JSONObject {
        val infos = MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.filter { !it.isEncoder }
        val decoders = JSONArray()
        for (info in infos) {
            decoders.put(
                JSONObject()
                    .put("name", info.name)
                    .put("types", JSONArray(info.supportedTypes.toList()))
                    .put("hardware", info.isHardwareAccelerated)
                    .put("softwareOnly", info.isSoftwareOnly)
                    .put("vendor", info.isVendor)
                    .put("alias", info.isAlias),
            )
        }
        val profiles = JSONObject()
        for ((mime, profile, label) in PROFILES) {
            val names = infos.filter { info ->
                info.supportedTypes.any { it.equals(mime, true) } &&
                    info.getCapabilitiesForType(mime).profileLevels.any { it.profile == profile }
            }.map { it.name }
            profiles.put(label, JSONArray(names))
        }
        val uhd = infos.filter { info ->
            info.supportedTypes.any { it.equals(MediaFormat.MIMETYPE_VIDEO_HEVC, true) } &&
                info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_HEVC).videoCapabilities
                    ?.isSizeSupported(UHD_WIDTH, UHD_HEIGHT) == true
        }.map { it.name }
        return JSONObject()
            .put("model", Build.MODEL)
            .put("sdk", Build.VERSION.SDK_INT)
            .put("release", Build.VERSION.RELEASE)
            .put("abi", Build.SUPPORTED_ABIS.firstOrNull())
            .put("hardware", Build.HARDWARE)
            .put("fingerprint", Build.FINGERPRINT)
            .put("isEmulator", Build.HARDWARE.contains("ranchu") || Build.FINGERPRINT.contains("generic"))
            .put("media3", MediaLibraryInfo.VERSION)
            .put("decoderCount", decoders.length())
            .put("decoders", decoders)
            .put("profileSupport", profiles)
            .put("hevc4kDecoders", JSONArray(uhd))
    }

    fun verdictOf(result: FileResult): String {
        val wantsPicture = result.expected.has("video")
        val wantsSound = result.expected.optJSONArray("audio")?.length() ?: 0 > 0
        val picture = !wantsPicture || result.videoFramesRendered > 0
        val sound = !wantsSound || result.audioBuffersRendered > 0
        if (picture && sound) return PLAYS
        val failed = result.observation.errorLines().isNotEmpty() || !result.reachedPosition
        return when {
            failed -> FAILS
            sound -> NO_PICTURE
            picture -> NO_SOUND
            else -> FAILS
        }
    }

    fun causeOf(result: FileResult): String {
        val tracks = result.observation.tracks
        val worst = tracks.firstOrNull { it.type in listOf("video", "audio") && it.support != "HANDLED" }
        val parts = ArrayList<String>()
        if (tracks.isEmpty()) parts += "the container gave the player no tracks"
        if (worst != null) {
            parts += when {
                worst.decodersOnDevice.isEmpty() -> "no ${worst.mime} decoder on this device"
                else -> "${worst.type} track ${worst.mime} ${worst.codecs.orEmpty()} is ${worst.support} " +
                    "(decoders: ${worst.decodersOnDevice.joinToString()})"
            }
        }
        result.observation.errorLines().firstOrNull()?.let { parts += it }
        if (result.timedOut && parts.isEmpty()) parts += "no position progress within the time allowed"
        return parts.joinToString("; ")
    }

    fun fileJson(result: FileResult): JSONObject {
        val seen = result.observation
        val tracks = JSONArray()
        for (track in seen.tracks) {
            tracks.put(
                JSONObject()
                    .put("type", track.type).put("mime", track.mime).put("codecs", track.codecs)
                    .put("channels", track.channels).put("sampleRate", track.sampleRate)
                    .put("width", track.width).put("height", track.height).put("frameRate", track.frameRate.toDouble())
                    .put("language", track.language).put("label", track.label)
                    .put("selected", track.selected).put("support", track.support)
                    .put("decodersOnDevice", JSONArray(track.decodersOnDevice)),
            )
        }
        return JSONObject()
            .put("id", result.id).put("file", result.file)
            .put("verdict", verdictOf(result)).put("cause", causeOf(result))
            .put("expected", result.expected)
            .put("tracks", tracks)
            .put("videoDecoder", seen.videoDecoder).put("audioDecoder", seen.audioDecoder)
            .put("firstFrameAtMs", seen.firstFrameAtMs).put("audioAdvancedAtMs", seen.audioAdvancedAtMs)
            .put("readyAtMs", seen.readyAtMs)
            .put("videoFramesRendered", result.videoFramesRendered).put("videoFramesDropped", seen.droppedFrames)
            .put("audioBuffersRendered", result.audioBuffersRendered)
            .put("videoFormatFrameRate", seen.videoFormatFrameRate.toDouble())
            .put("videoSize", "${seen.videoWidth}x${seen.videoHeight}")
            .put("positionMs", result.positionMs).put("durationMs", result.durationMs)
            .put(
                "seekable",
                result.seekable
            ).put("seekedTo", result.seekedTo).put("seekReachedMs", result.seekReachedMs)
            .put("cueGroups", seen.cueGroups).put("cueKind", seen.cueKind)
            .put("errorCode", seen.errorCode)
            .put("errors", JSONArray(seen.errorLines()))
            .put("events", JSONArray(seen.eventLines().take(EVENT_LIMIT)))
    }

    const val CRASHED = "💥 the process crashed"

    fun crashJson(id: String, file: String, expected: JSONObject): JSONObject = JSONObject()
        .put("id", id).put("file", file).put("verdict", CRASHED)
        .put("cause", "the whole process died while this file was playing (a native decoder crash); see the crash log")
        .put("expected", expected).put("tracks", JSONArray())

    fun markdown(device: JSONObject, rows: List<JSONObject>): String {
        val out = StringBuilder()
        out.append("# Phone matrix: the app's own player\n\n")
        out.append(
            "Device: ${device.getString("model")} (API ${device.getInt("sdk")}, ${device.getString("hardware")}, "
        )
        out.append(if (device.getBoolean("isEmulator")) "EMULATOR" else "real device")
        out.append("), Media3 ${device.getString("media3")}, ${device.getInt("decoderCount")} decoders.\n\n")
        out.append("| File | Verdict | Picture | Sound | Seek | Subs | Video decoder | Audio decoder | Why |\n")
        out.append("|---|---|---|---|---|---|---|---|---|\n")
        for (r in rows) {
            val tracks = r.getJSONArray("tracks")
            val seen = (0 until tracks.length()).map { tracks.getJSONObject(it) }
            val video = seen.firstOrNull { it.getString("type") == "video" && it.getBoolean("selected") }
            val audio = seen.filter { it.getString("type") == "audio" }
            val subs = seen.filter { it.getString("type") == "text" }
            val wantsSubs = r.getJSONObject("expected").optJSONArray("subtitles")?.length() ?: 0
            out.append("| `${r.getString("id")}` | ${r.getString("verdict")} | ")
            out.append(
                video?.let {
                    "${it.optString("mime").removePrefix("video/")} ${it.optInt("width")}x${it.optInt("height")}, " +
                        "${r.optInt("videoFramesRendered")} frames"
                } ?: "-"
            )
            out.append(" | ")
            out.append(
                if (audio.isEmpty()) {
                    "-"
                } else {
                    audio.joinToString("; ") { a ->
                        "${a.optString("mime").removePrefix("audio/")} ${a.optInt("channels")}ch" +
                            "${if (a.optBoolean("selected")) " (played)" else ""} ${a.optString("support").lowercase()}"
                    }
                }
            )
            out.append(" | ")
            val seekedTo = r.optLong("seekedTo", -1)
            out.append(if (seekedTo > 0) (if (r.optLong("seekReachedMs", -1) >= 0) "ok" else "FAILED") else "-")
            out.append(" | ")
            out.append(
                if (wantsSubs == 0) "-" else "$wantsSubs offered, ${subs.size} seen, ${r.optInt("cueGroups")} cue(s)"
            )
            out.append(
                " | ${r.optString(
                    "videoDecoder",
                    "-"
                )} | ${r.optString("audioDecoder", "-")} | ${r.optString("cause")} |\n"
            )
        }
        return out.toString()
    }

    private const val UHD_WIDTH = 3840
    private const val UHD_HEIGHT = 2160
    private const val EVENT_LIMIT = 40
}
