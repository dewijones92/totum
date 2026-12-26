package com.dewijones92.totum.playback.cast

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.QualityLabel
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.Receiver
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.SendingText
import com.dewijones92.totum.domain.sending.Why
import com.dewijones92.totum.playback.CastCodecStep
import com.dewijones92.totum.playback.CastProblem
import com.dewijones92.totum.playback.CastStage
import com.dewijones92.totum.playback.NearbyConnection
import com.dewijones92.totum.playback.NearbyMiss

@Suppress("TooManyFunctions")
internal class CastStatus(private val tellTheApp: (Bundle) -> Unit) : CastTvPort {

    private val main = Handler(Looper.getMainLooper())

    @Volatile
    private var tv: CastTv? = null
    private var refusals: Map<String, String> = emptyMap()
    private var sent: Map<String, QualityLabel> = emptyMap()
    private var fetchingHeights: Map<String, Int> = emptyMap()
    private var droppedFrom: Map<String, Int> = emptyMap()
    private var codecSteps: Map<String, CastCodecStep> = emptyMap()
    private var problem: CastProblem? = null
    private var failure: Pair<String, String>? = null
    private var stage: Triple<String, CastStage, Int?>? = null
    private var screens: List<Screen> = emptyList()
    private var screenPage: String? = null
    private var nearbyDevice: String? = null
    private var nearbyConnection: NearbyConnection? = null
    private var nearbyConnections = 0
    private var nearbyMiss: NearbyMiss? = null
    private var nearbyProblem: String? = null
    private var nearbyVolume: Int? = null
    private var nearbyRefusal: NearbyRefusal? = null
    private var nearbyRefusals = 0
    private var pictureParked = false
    private var sending: List<Sending> = emptyList()
    private val sendings = PhoneSendings(onMain = { main.post(it) }) { all ->
        sending = all
        publish()
    }

    override fun current(): CastTv? = tv

    override fun sendings(mediaId: String): SendingRecorder? = sendings.active

    fun connecting(to: Receiver) = sendings.connecting(to)

    override fun videos(
        refused: Map<String, String>,
        sent: Map<String, QualityLabel>,
        fetchingHeights: Map<String, Int>,
        droppedFrom: Map<String, Int>,
    ) {
        main.post {
            refusals = refused
            this.sent = sent
            this.fetchingHeights = fetchingHeights
            this.droppedFrom = droppedFrom
            publish()
        }
    }

    override fun codecSteps(steps: Map<String, CastCodecStep>) {
        main.post {
            if (codecSteps == steps) return@post
            codecSteps = steps
            publish()
        }
    }

    override fun problem(now: CastProblem?) {
        main.post {
            if (problem == now) return@post
            problem = now
            publish()
        }
    }

    override fun failed(mediaId: String, reason: String?) {
        main.post {
            val next = reason?.let { mediaId to it }
            if (next == null && failure?.first != mediaId) return@post
            if (failure == next) return@post
            Diag.log("cast", "$mediaId: failure notice ${reason ?: "cleared"}")
            failure = next
            publish()
        }
    }

    override fun stage(mediaId: String, now: CastStage?, percent: Int?) {
        main.post {
            val next = now?.let { Triple(mediaId, it, percent) }
            if (next == null && stage?.first != mediaId) return@post
            if (stage == next) return@post
            if (stage?.second != next?.second) Diag.log("cast", "$mediaId: stage ${now ?: "done (the TV is fetching)"}")
            stage = next
            publish()
        }
    }

    fun pictureParked(parked: Boolean) {
        if (pictureParked == parked) return
        pictureParked = parked
        publish()
    }

    fun screens(present: List<Screen>) {
        main.post {
            screens = present
            publish()
        }
    }

    fun screenPage(url: String?) {
        main.post {
            screenPage = url
            publish()
        }
    }

    fun nearby(deviceName: String?, problem: String? = null, volumePercent: Int? = null, deviceId: String? = null) {
        main.post {
            nearbyDevice = deviceName
            nearbyConnection = deviceId?.let { NearbyConnection(it, ++nearbyConnections) }
            nearbyProblem = problem
            nearbyVolume = volumePercent
            publish()
        }
    }

    fun nearbyMissed(deviceId: String, problem: String) {
        main.post {
            sendings.didNotConnect(Why(Reason.DID_NOT_CONNECT, problem))
            nearbyMiss = NearbyMiss(deviceId, (nearbyMiss?.count ?: 0) + 1)
            nearbyProblem = problem
            publish()
        }
    }

    fun nearbyVolume(percent: Int?) {
        main.post {
            if (nearbyVolume == percent) return@post
            nearbyVolume = percent
            publish()
        }
    }

    fun nearbyRefused(refusal: NearbyRefusal) {
        main.post {
            nearbyRefusal = refusal
            nearbyRefusals++
            publish()
        }
    }

    fun nearbyProblem(message: String?) {
        main.post {
            if (nearbyProblem == message) return@post
            nearbyProblem = message
            publish()
        }
    }

    fun connected(now: CastTv?, to: Receiver? = null) {
        tv = now
        if (now == null) sendings.ended() else sendings.connected(to ?: Receiver(now.name))
        if (now == null) {
            refusals = emptyMap()
            sent = emptyMap()
            fetchingHeights = emptyMap()
            droppedFrom = emptyMap()
            codecSteps = emptyMap()
            problem = null
            failure = null
            stage = null
        }
        publish()
    }

    private fun publish() {
        val extras = Bundle().apply {
            tv?.let { putString(EXTRA_CAST_DEVICE, it.name) }
            putBundle(EXTRA_CAST_REFUSED, Bundle().apply { refusals.forEach(::putString) })
            problem?.let { putString(EXTRA_CAST_PROBLEM, it.name) }
            failure?.let { (id, reason) ->
                putString(EXTRA_CAST_FAILED_ITEM, id)
                putString(EXTRA_CAST_FAILED_REASON, reason)
            }
            stage?.let { (id, now, percent) ->
                putString(EXTRA_CAST_STAGE_ITEM, id)
                putString(EXTRA_CAST_STAGE, now.name)
                percent?.let { putInt(EXTRA_CAST_STAGE_PERCENT, it) }
            }
            putSentVideos()
            putBundle(EXTRA_CAST_FETCH_HEIGHT, Bundle().apply { fetchingHeights.forEach(::putInt) })
            putBundle(EXTRA_SCREENS, Bundle().apply { screens.forEach { putString(it.id, it.name) } })
            screenPage?.let { putString(EXTRA_SCREEN_PAGE, it) }
            putNearby()
            putStringArrayList(EXTRA_SENDINGS, ArrayList(sending.map(SendingText::write)))
            putBoolean(EXTRA_PICTURE_PARKED, pictureParked)
        }
        tellTheApp(extras)
    }

    private fun Bundle.putNearby() {
        nearbyDevice?.let { putString(EXTRA_NEARBY_DEVICE, it) }
        nearbyConnection?.let {
            putString(EXTRA_NEARBY_ID, it.deviceId)
            putInt(EXTRA_NEARBY_COUNT, it.count)
        }
        nearbyMiss?.let {
            putString(EXTRA_NEARBY_MISSED_ID, it.deviceId)
            putInt(EXTRA_NEARBY_MISSED_COUNT, it.count)
        }
        nearbyProblem?.let { putString(EXTRA_NEARBY_PROBLEM, it) }
        nearbyVolume?.let { putInt(EXTRA_NEARBY_VOLUME, it) }
        putInt(EXTRA_NEARBY_REFUSALS, nearbyRefusals)
        nearbyRefusal?.let {
            putString(EXTRA_NEARBY_REFUSED_ITEM, it.mediaId)
            putString(EXTRA_NEARBY_REFUSED_REASON, it.reason)
            putLong(EXTRA_NEARBY_REFUSED_AT, it.atMs)
            putBoolean(EXTRA_NEARBY_REFUSED_MOVES_ON, it.mayMoveOn)
        }
    }

    private fun Bundle.putSentVideos() {
        putBundle(EXTRA_CAST_SENT_HEIGHT, Bundle().apply { sent.forEach { (id, label) -> putInt(id, label.height) } })
        putBundle(EXTRA_CAST_SENT_CODEC, Bundle().apply { sent.forEach { (id, label) -> putFamily(id, label) } })
        putBundle(EXTRA_CAST_DROPPED_FROM, Bundle().apply { droppedFrom.forEach(::putInt) })
        putBundle(
            EXTRA_CAST_CODEC_STEP,
            Bundle().apply { codecSteps.forEach { (id, step) -> putString(id, step.encode()) } }
        )
    }

    private fun Bundle.putFamily(id: String, label: QualityLabel) {
        label.family?.let { putString(id, it.name) }
    }

    companion object {
        const val EXTRA_CAST_DEVICE: String = "cast_device"
        const val EXTRA_CAST_REFUSED: String = "cast_refused"
        const val EXTRA_CAST_SENT_HEIGHT: String = "cast_sent_height"
        const val EXTRA_CAST_SENT_CODEC: String = "cast_sent_codec"
        const val EXTRA_CAST_DROPPED_FROM: String = "cast_dropped_from"
        const val EXTRA_CAST_CODEC_STEP: String = "cast_codec_step"
        const val EXTRA_CAST_PROBLEM: String = "cast_problem"
        const val EXTRA_CAST_FAILED_ITEM: String = "cast_failed_item"
        const val EXTRA_CAST_FAILED_REASON: String = "cast_failed_reason"
        const val EXTRA_CAST_STAGE: String = "cast_stage"
        const val EXTRA_CAST_STAGE_ITEM: String = "cast_stage_item"
        const val EXTRA_CAST_STAGE_PERCENT: String = "cast_stage_percent"
        const val EXTRA_CAST_FETCH_HEIGHT: String = "cast_fetch_height"
        const val EXTRA_SENDINGS: String = "sendings"
        const val EXTRA_SCREENS: String = "screens"
        const val EXTRA_SCREEN_PAGE: String = "screen_page"
        const val EXTRA_NEARBY_DEVICE: String = "nearby_device"
        const val EXTRA_NEARBY_ID: String = "nearby_connection_id"
        const val EXTRA_NEARBY_COUNT: String = "nearby_connection_count"
        const val EXTRA_NEARBY_MISSED_ID: String = "nearby_missed_id"
        const val EXTRA_NEARBY_MISSED_COUNT: String = "nearby_missed_count"
        const val EXTRA_NEARBY_PROBLEM: String = "nearby_problem"
        const val EXTRA_NEARBY_VOLUME: String = "nearby_volume"
        const val EXTRA_NEARBY_REFUSALS: String = "nearby_refusals"
        const val EXTRA_NEARBY_REFUSED_ITEM: String = "nearby_refused_item"
        const val EXTRA_NEARBY_REFUSED_REASON: String = "nearby_refused_reason"
        const val EXTRA_NEARBY_REFUSED_AT: String = "nearby_refused_at"
        const val EXTRA_NEARBY_REFUSED_MOVES_ON: String = "nearby_refused_moves_on"
        const val EXTRA_PICTURE_PARKED: String = "picture_parked"
    }
}
