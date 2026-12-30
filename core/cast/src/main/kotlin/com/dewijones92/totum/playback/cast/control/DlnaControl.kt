package com.dewijones92.totum.playback.cast.control

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.playback.cast.CastFormat

@Suppress("TooManyFunctions", "LongParameterList")
public class DlnaControl(
    private val descriptionUrl: String,
    private val label: String,
    private val http: UpnpHttp = JdkUpnpHttp(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val pollMs: Long = POLL_MS,
    private val polls: Boolean = true,
    loadHttp: UpnpHttp = JdkUpnpHttp(LOAD_TIMEOUT_MS),
) : CastControl {

    override val way: SendWay get() = SendWay.DLNA

    override val format: CastFormat get() = CastFormat.HLS

    override val keepsAddressesPrivate: Boolean get() = true

    override val model: String? get() = device?.model ?: device?.friendlyName

    override val showsPictures: Boolean get() = picturesListed

    private val soap = UpnpSoap(http)

    private val patientSoap = UpnpSoap(loadHttp)

    @Volatile private var device: UpnpDevice? = null

    @Volatile private var listed: String = ""

    @Volatile private var picturesListed = true

    @Volatile private var deviceVolume: Int? = null

    @Volatile override var whyFailed: WhyItFailed? = null
        private set

    private val watch = RendererWatch(
        label,
        clock,
        pollMs,
        polls,
        look = ::look,
        seekNow = ::seekNow,
        extras = ::readVolume,
    )

    override var onEnded: (failed: Boolean) -> Unit by watch::onEnded
    override var onLost: (reason: String) -> Unit by watch::onLost
    override var onPlaysNow: (playing: Boolean) -> Unit by watch::onPlaysNow
    override var onStartMissed: (wantedMs: Long) -> Unit by watch::onStartMissed

    private fun avTransport() = device?.service(UpnpDevice.AV_TRANSPORT)

    private fun rendering() = device?.service(UpnpDevice.RENDERING_CONTROL)

    private fun transport(
        action: String,
        vararg more: Pair<String, String>,
        by: UpnpSoap = soap,
    ): Map<String, String> {
        val service = avTransport() ?: throw java.io.IOException("$label has no AVTransport service")
        return by.call(service, action, listOf("InstanceID" to "0") + more)
    }

    override suspend fun reachable(): Boolean {
        if (device != null && !watch.isLoaded) return refresh()
        if (device != null) return true
        return try {
            val answer = http.get(descriptionUrl)
            check(answer.status in HTTP_OK) { "HTTP ${answer.status}" }
            val found = UpnpDevice.parse(answer.body, descriptionUrl)
            check(found.service(UpnpDevice.AV_TRANSPORT) != null) { "no AVTransport service in the description" }
            device = found
            Diag.log(
                "cast-target",
                "$label: DLNA renderer ${found.friendlyName} (${found.model}), services " +
                    found.services.joinToString { it.type.substringAfter("service:").substringBefore(":") },
            )
            readSinks()
            readVolume()
            true
        } catch (e: java.io.IOException) {
            Diag.warn("cast-target", "$label: DLNA description $descriptionUrl could not be read", e)
            false
        } catch (e: IllegalStateException) {
            Diag.warn("cast-target", "$label: DLNA description $descriptionUrl is not a renderer", e)
            false
        } catch (e: org.xml.sax.SAXException) {
            Diag.warn("cast-target", "$label: DLNA description $descriptionUrl is not XML", e)
            false
        }
    }

    private fun refresh(): Boolean = try {
        http.get(descriptionUrl).status in HTTP_OK
    } catch (e: java.io.IOException) {
        Diag.warn("cast-target", "$label: DLNA renderer did not answer at $descriptionUrl", e)
        false
    }

    private fun readSinks() {
        val service = device?.service(UpnpDevice.CONNECTION_MANAGER) ?: return
        try {
            val sink = soap.call(service, "GetProtocolInfo")["Sink"].orEmpty()
            listed = sink
            picturesListed = takesPictures(sink)
            val pictures = if (picturesListed) {
                "video or HLS listed, so it is sent the picture"
            } else {
                "no video format listed, so it gets sound only"
            }
            Diag.log(
                "cast-target",
                "$label: accepts ${sink.split(',').size} format(s); " +
                    "HLS as ${hlsMimeFrom(sink, picture = false) ?: "not listed, sending " + CastFormat.HLS_MIME}, " +
                    "with a picture as ${hlsMimeFrom(sink, picture = true) ?: CastFormat.HLS_MIME}; $pictures " +
                    "(sink: ${sink.take(SINK_LOGGED)})",
            )
        } catch (e: java.io.IOException) {
            Diag.warn("cast-target", "$label: GetProtocolInfo failed; sending HLS as ${CastFormat.HLS_MIME}", e)
        }
    }

    private fun readVolume() {
        val service = rendering() ?: return
        try {
            val level = soap.call(
                service,
                "GetVolume",
                listOf("InstanceID" to "0", "Channel" to "Master"),
            )["CurrentVolume"]
            deviceVolume = level?.trim()?.toIntOrNull()
            Diag.log("cast-target", "$label: the renderer's volume is ${deviceVolume ?: "unreadable"}%")
        } catch (e: java.io.IOException) {
            Diag.log("cast-target", "$label: no readable volume (${e.message}); the fade will not move this device")
        }
    }

    override fun takes(file: FileKind): TakesFile =
        SinkList(listed).spellingOf(file.type)?.let(TakesFile::As) ?: TakesFile.No(NoOriginal.NOT_ON_ITS_LIST)

    override fun hears(sound: String): Takes = SinkList(listed).hears(sound)

    override val readsSubtitlesBeside: Takes get() = SinkList(listed).readsSubtitles()

    override val saysItTakes: String? get() = listed.ifBlank { null }

    override fun load(url: String, contentType: String, title: String, startAtMs: Long, picture: Boolean): Unit =
        load(CastLoad(url, contentType, title, startAtMs, picture))

    override fun load(what: CastLoad) {
        watch.beforeLoad()
        whyFailed = null
        val shown = what.picture && picturesListed
        val mime = what.contentType.takeIf { what.file != null } ?: hlsMimeFrom(listed, shown) ?: what.contentType
        val upnpClass = when {
            what.file?.kind?.still == true -> Didl.PHOTO
            shown -> Didl.VIDEO
            else -> Didl.MUSIC
        }
        val described =
            Didl.item(what.title, what.url, Didl.protocolInfo(mime, what.file), upnpClass, what.file, what.subtitles)
        try {
            letGoOfWhatPlays()
            transport(
                "SetAVTransportURI",
                "CurrentURI" to what.url,
                "CurrentURIMetaData" to described,
                by = patientSoap,
            )
            transport("Play", "Speed" to "1", by = patientSoap)
        } catch (e: java.io.IOException) {
            Diag.warn("cast-target", "$label: load of \"${what.title}\" was refused: ${e.message}")
            whyFailed = notReached(descriptionUrl, e)
            watch.refused()
            return
        }
        watch.loaded(what.startAtMs)
        val whole = what.file?.let { " whole=${it.bytes} bytes, ${it.durationMs ?: "unknown"}ms" }.orEmpty()
        Diag.log(
            "cast-target",
            "$label: DLNA load sent as $mime $upnpClass from=${what.startAtMs}ms$whole " +
                "subtitles beside it=${what.subtitles?.run { language ?: "und" } ?: "none"} \"${what.title}\"",
        )
    }

    /**
     * A device that is still letting go of the old film when the new address comes can play the sound of the new one
     * and leave the last picture of the old one standing, and it does not tell. So it is asked until it has stopped.
     */
    private fun letGoOfWhatPlays() {
        val began = System.nanoTime()
        var answer = "nothing, for the Stop was not taken"
        try {
            transport("Stop", by = patientSoap)
            answer = "nothing, though it took the Stop"
            val took = System.nanoTime()
            do {
                val leftMs = STOPS_WITHIN_MS - msSince(took)
                val inTime = UpnpSoap(http.within(leftMs.coerceAtLeast(ASKED_EVERY_MS).toInt()))
                answer = said("GetTransportInfo", inTime)["CurrentTransportState"].orEmpty()
                val asksAgain = answer !in HAS_STOPPED && msSince(took) < STOPS_WITHIN_MS
                if (asksAgain) Thread.sleep(ASKED_EVERY_MS)
            } while (asksAgain)
        } catch (e: java.io.IOException) {
            answer += " (${e.message})"
        }
        Diag.log("cast-target", "dewidebug $label: ${msSince(began)}ms after it was told to stop it says \"$answer\"")
    }

    private fun msSince(nanos: Long): Long = (System.nanoTime() - nanos) / NANOS_IN_MS

    public fun poll(readVolumeToo: Boolean = false) {
        watch.poll(readVolumeToo)
    }

    private fun said(question: String, by: UpnpSoap = soap): Map<String, String> =
        transport(question, by = by).ifEmpty { throw java.io.IOException("$question was answered with nothing") }

    private fun look(): RendererSnapshot {
        val state = said("GetTransportInfo")
        val position = said("GetPositionInfo")
        val placeMs = UpnpTime.parse(position["RelTime"])
        val transportState = state["CurrentTransportState"].orEmpty()
        val status = state["CurrentTransportStatus"].orEmpty()
        return RendererSnapshot(
            state = when (transportState) {
                "PLAYING" -> RendererState.PLAYING
                "PAUSED_PLAYBACK" -> RendererState.PAUSED
                in HAS_STOPPED -> RendererState.OVER
                else -> RendererState.OTHER
            },
            positionMs = placeMs ?: 0,
            durationMs = UpnpTime.parse(position["TrackDuration"])?.takeIf { it > 0 },
            errored = status == "ERROR_OCCURRED",
            detail = "$transportState (status ${status.ifEmpty { "unreported" }})",
            tellsItsPlace = placeMs != null,
        )
    }

    private fun seekNow(positionMs: Long) {
        try {
            transport("Seek", "Unit" to "REL_TIME", "Target" to UpnpTime.format(positionMs))
            Diag.log("cast-target", "$label: seek to ${UpnpTime.format(positionMs)}")
        } catch (e: java.io.IOException) {
            Diag.warn("cast-target", "$label: seek to ${positionMs}ms refused: ${e.message}")
        }
    }

    override fun pause(paused: Boolean) {
        try {
            if (paused) transport("Pause") else transport("Play", "Speed" to "1")
        } catch (e: java.io.IOException) {
            Diag.warn("cast-target", "$label: ${if (paused) "pause" else "resume"} refused: ${e.message}")
        }
    }

    override fun seek(positionMs: Long): Unit = watch.seek(positionMs)

    override fun volume(percent: Int) {
        val service = rendering()
        if (service == null) {
            Diag.log("cast-target", "$label: volume $percent% not sent, the renderer has no RenderingControl")
            return
        }
        try {
            soap.call(
                service,
                "SetVolume",
                listOf(
                    "InstanceID" to "0",
                    "Channel" to "Master",
                    "DesiredVolume" to percent.coerceIn(0, MAX_PERCENT).toString(),
                ),
            )
            deviceVolume = percent
            Diag.log("cast-target", "$label: volume set to $percent%")
        } catch (e: java.io.IOException) {
            Diag.warn("cast-target", "$label: volume $percent% refused: ${e.message}")
        }
    }

    override fun volumeRefusal(): String? =
        if (device != null && rendering() == null) {
            "it takes no volume from Totum, so use its own remote"
        } else {
            null
        }

    override fun volumePercent(): Int? = deviceVolume

    override fun stop() {
        if (!watch.stopped()) {
            Diag.log("cast-target", "$label: stop not sent, nothing is loaded from Totum")
            return
        }
        try {
            transport("Stop")
        } catch (e: java.io.IOException) {
            Diag.warn("cast-target", "$label: stop refused: ${e.message}")
        }
    }

    override fun release() {
        Diag.log("cast-target", "$label: release needs nothing for a DLNA renderer")
    }

    override fun reading(): CastReading? = watch.reading

    public companion object {
        private const val POLL_MS = 1_000L
        private const val STOPS_WITHIN_MS = 3_000L
        private const val ASKED_EVERY_MS = 50L
        private const val NANOS_IN_MS = 1_000_000L
        private val HAS_STOPPED = setOf("STOPPED", "NO_MEDIA_PRESENT")
        public const val LOAD_TIMEOUT_MS: Int = 20_000
        private const val SINK_LOGGED = 240
        private const val MAX_PERCENT = 100
        private val HTTP_OK = 200..299
        public val HLS_MIMES: Set<String> = setOf(
            "application/vnd.apple.mpegurl",
            "application/x-mpegurl",
            "audio/mpegurl",
            "audio/x-mpegurl",
            "application/x-hls",
        )

        private fun mimesOf(sink: String): List<String> = sink.split(',').mapNotNull { entry ->
            entry.trim().split(':').getOrNull(2)?.trim()?.lowercase()
        }

        public fun hlsMimeFrom(sink: String, picture: Boolean): String? = sink.split(',').mapNotNull { entry ->
            entry.trim().split(':').getOrNull(2)?.trim()
        }.firstOrNull { it.lowercase() in HLS_MIMES && !(picture && it.startsWith("audio/", ignoreCase = true)) }

        public fun takesPictures(sink: String): Boolean {
            val mimes = mimesOf(sink)
            return mimes.isEmpty() || mimes.any { mime ->
                mime == "*" || mime.startsWith("video/") || mime in HLS_MIMES && !mime.startsWith("audio/")
            }
        }
    }
}
