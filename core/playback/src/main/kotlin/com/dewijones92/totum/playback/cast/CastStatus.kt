package com.dewijones92.totum.playback.cast

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.dewijones92.totum.domain.QualityLabel
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.Receiver
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.SendingText
import com.dewijones92.totum.domain.sending.Why
import com.dewijones92.totum.playback.NearbyConnection
import com.dewijones92.totum.playback.NearbyMiss

@Suppress("TooManyFunctions")
internal class CastStatus(private val tellTheApp: (Bundle) -> Unit) : CastTvPort {

    private val main = Handler(Looper.getMainLooper())

    @Volatile
    private var tv: CastTv? = null
    private var way = SendWay.UNKNOWN
    private var refusals: Map<String, String> = emptyMap()
    private var sent: Map<String, QualityLabel> = emptyMap()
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
    private var gone: GoneDevice? = null
    private var goneCount = 0
    private var pictureParked = false
    private var sending: List<Sending> = emptyList()
    private val sendings = PhoneSendings(onMain = { main.post(it) }) { all ->
        sending = all
        all.forEach { one -> one.itemId?.let { id -> one.fetched?.let { onFetched(id, it.bytes) } } }
        publish()
    }

    /** What sends to a nearby device gives the item up; the card says why by itself. */
    @Volatile
    var onFileGone: (mediaId: String) -> Unit = {}

    /** How much of an item was fetched here so far, whoever fetched it. */
    var onFetched: (mediaId: String, bytes: Long) -> Unit = { _, _ -> }

    override fun current(): CastTv? = tv

    override fun fileGone(mediaId: String) = onFileGone(mediaId)

    override fun sendings(mediaId: String): SendingRecorder? = sendings.active

    fun connecting(to: Receiver) = sendings.connecting(to)

    fun onlySound(why: OnlySound?) = sendings.onlySound(why)

    override fun videos(refused: Map<String, String>, sent: Map<String, QualityLabel>) {
        main.post {
            refusals = refused
            this.sent = sent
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

    /** Null for a device that had nothing of ours. Whoever connects next ends it. */
    fun wentAway(gone: GoneDevice?) {
        this.gone = gone
        if (gone != null) goneCount++
        connected(null)
    }

    fun connected(now: CastTv?, to: Receiver? = null) {
        tv = now
        if (now != null) gone = null
        val receiver = now?.let { to ?: Receiver(it.name) }
        way = receiver?.way ?: SendWay.UNKNOWN
        if (receiver == null) sendings.ended() else sendings.connected(receiver)
        if (now == null) {
            refusals = emptyMap()
            sent = emptyMap()
        }
        publish()
    }

    private fun publish() {
        val extras = Bundle().apply {
            tv?.let {
                putString(EXTRA_CAST_DEVICE, it.name)
                putBoolean(EXTRA_CAST_SHOWS_PICTURES, it.showsPictures)
                putString(EXTRA_CAST_WAY, way.name)
            }
            putBundle(EXTRA_CAST_REFUSED, Bundle().apply { refusals.forEach(::putString) })
            putBundle(
                EXTRA_CAST_SENT_HEIGHT,
                Bundle().apply { sent.forEach { (id, label) -> putInt(id, label.height) } },
            )
            putBundle(EXTRA_SCREENS, Bundle().apply { screens.forEach { putString(it.id, it.name) } })
            screenPage?.let { putString(EXTRA_SCREEN_PAGE, it) }
            putNearby()
            putInt(EXTRA_GONE_COUNT, goneCount)
            gone?.let {
                putString(EXTRA_GONE_DEVICE, it.name)
                putString(EXTRA_GONE_ITEM, it.itemId)
                putLong(EXTRA_GONE_AT, it.atMs)
                putBoolean(EXTRA_GONE_OVER, it.wasOver)
            }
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
            putBoolean(EXTRA_NEARBY_REFUSED_FILE_GONE, it.fileIsGone)
            putBoolean(EXTRA_NEARBY_REFUSED_RAN_OUT, it.wantsANewAddress)
            putBoolean(EXTRA_NEARBY_REFUSED_PAUSED, it.isPaused)
        }
    }

    companion object {
        const val EXTRA_CAST_DEVICE: String = "cast_device"
        const val EXTRA_CAST_SHOWS_PICTURES: String = "cast_shows_pictures"
        const val EXTRA_CAST_WAY: String = "cast_way"
        const val EXTRA_CAST_REFUSED: String = "cast_refused"
        const val EXTRA_CAST_SENT_HEIGHT: String = "cast_sent_height"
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
        const val EXTRA_NEARBY_REFUSED_FILE_GONE: String = "nearby_refused_file_gone"
        const val EXTRA_NEARBY_REFUSED_RAN_OUT: String = "nearby_refused_ran_out"
        const val EXTRA_NEARBY_REFUSED_PAUSED: String = "nearby_refused_paused"
        const val EXTRA_GONE_COUNT: String = "gone_count"
        const val EXTRA_GONE_DEVICE: String = "gone_device"
        const val EXTRA_GONE_ITEM: String = "gone_item"
        const val EXTRA_GONE_AT: String = "gone_at"
        const val EXTRA_GONE_OVER: String = "gone_over"
        const val EXTRA_PICTURE_PARKED: String = "picture_parked"
    }
}
