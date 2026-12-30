package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.Http
import com.dewijones92.totum.playback.cast.control.CannotPlay
import com.dewijones92.totum.playback.cast.control.UpnpAnswer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

public data class TvFacts(
    val id: String,
    val name: String,
    val codecs: String,
    val height: Int?,
)

public class TvTimings(
    public val reportMs: Long = 1_000L,
    public val retryMs: Long = 1_000L,
    public val lostAfterMs: Long = 60_000L,
)

@Serializable
internal data class TvPhoneNow(
    val title: String = "",
    val by: String? = null,
    val playing: Boolean = false,
    val here: Boolean = false,
)

@Serializable
private data class TvHelloAnswer(val after: Long = 0L, val now: TvPhoneNow? = null)

@Serializable
private data class TvStateAnswer(val now: TvPhoneNow? = null, val coming: Boolean = false)

@Serializable
private data class TvCommand(
    @SerialName("do") val what: String = "",
    val load: Long = 0L,
    val url: String = "",
    val pos: Long = 0L,
    val play: Boolean = false,
    val rate: Float = 1f,
    val title: String = "",
    val direct: Boolean = false,
    val level: Double = 1.0,
    val anyway: Boolean = false,
)

@Serializable
private data class TvNumbered(val n: Long, val command: TvCommand)

private fun flag(on: Boolean) = if (on) "1" else "0"

internal enum class TvOver { LEFT, LOST, SENT_AWAY }

internal class TvSession(
    private val line: TvLine,
    private val player: TvPlayer,
    private val timings: TvTimings,
    private val clock: () -> Long,
    private val onChange: () -> Unit,
    private val onOver: (TvSession, TvOver) -> Unit,
) {
    val phoneId: String get() = line.phoneId
    val phone: String get() = line.phone

    @Volatile var phoneNow: TvPhoneNow? = null
        private set

    @Volatile var coming: Boolean = false
        private set

    @Volatile var loaded: TvLoad? = null
        private set

    @Volatile var refused: TvFailure? = null
        private set

    private val asked = AtomicBoolean()
    private val over = AtomicBoolean()
    private val reportWaits = AtomicBoolean()
    private val desk = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "tv-report").apply { isDaemon = true }
    }

    @Volatile private var greeted = false

    @Volatile private var heardAtMs = clock()

    private var after: Long? = null

    fun start() {
        Thread(::follow, "tv-follow").apply { isDaemon = true }.start()
        desk.scheduleWithFixedDelay(::beat, timings.reportMs, timings.reportMs, TimeUnit.MILLISECONDS)
    }

    fun reportSoon() {
        if (reportWaits.compareAndSet(false, true)) {
            onDesk {
                reportWaits.set(false)
                report()
            }
        }
    }

    /** Whether somebody did something since the last time this was read: on the phone, or with the remote. */
    fun wasAsked(): Boolean = asked.getAndSet(false)

    fun ask(action: String, otherwise: () -> Unit) = onDesk {
        asked.set(true)
        val answer = line.call("do", "action" to action)
        Diag.log(TAG, "dewidebug the remote asks ${line.inLogs} for $action: ${answer?.status ?: "no answer"}")
        if (answer?.status != Http.OK) otherwise()
    }

    fun leave() {
        onDesk { line.call("bye") }
        finish(TvOver.LEFT)
    }

    private fun onDesk(work: () -> Unit) {
        if (!over.get()) runCatching { desk.execute(work) }
    }

    private fun finish(why: TvOver) {
        if (!over.compareAndSet(false, true)) return
        desk.shutdown()
        Diag.log(TAG, "dewidebug the link to ${line.inLogs} is over: $why")
        onOver(this, why)
    }

    private fun follow() {
        while (!over.get()) {
            val answer = if (greeted) line.poll(after ?: 0L) else line.hello()
            if (over.get()) return
            when {
                answer == null -> pauseBeforeTrying()
                answer.status == Http.OK -> heard(answer)
                line.sentAway(answer) -> return finish(TvOver.SENT_AWAY)
                else -> {
                    val said = "${answer.status} ${answer.body}"
                    Diag.log(TAG, "dewidebug ${line.inLogs} answered $said; saying hello again")
                    greeted = false
                    pauseBeforeTrying()
                }
            }
        }
    }

    private fun heard(answer: UpnpAnswer) {
        heardAtMs = clock()
        try {
            if (greeted) {
                TvWire.json.decodeFromString<List<TvNumbered>>(answer.body).forEach(::obey)
            } else {
                val said = TvWire.json.decodeFromString<TvHelloAnswer>(answer.body)
                if (after == null) after = said.after
                phoneNow = said.now
                greeted = true
                Diag.log(TAG, "dewidebug ${line.inLogs} answered the hello [after=$after]")
                onChange()
            }
        } catch (e: SerializationException) {
            Diag.warn(TAG, "dewidebug ${line.inLogs} said something this TV does not understand", e)
            pauseBeforeTrying()
        }
    }

    private fun obey(numbered: TvNumbered) {
        if (over.get()) return
        asked.set(true)
        after = numbered.n
        val command = numbered.command
        Diag.log(TAG, "dewidebug #${numbered.n} from ${line.inLogs}: ${command.what} [load=${command.load}]")
        when (command.what) {
            "load" -> load(command)
            "play" -> player.play()
            "pause" -> player.pause()
            "seek" -> player.seekTo(command.pos.coerceAtLeast(0))
            "rate" -> player.rate(command.rate)
            "volume" -> player.volume((command.level.coerceIn(0.0, 1.0) * PERCENT).roundToInt())
            "stop" -> {
                loaded = null
                refused = null
                player.stop()
            }
            else -> Diag.warn(TAG, "dewidebug this TV cannot do \"${command.what}\" yet; ignored")
        }
        onChange()
        reportSoon()
    }

    private fun load(command: TvCommand) {
        val address = if (command.direct) null else line.ownAddress(command.url)
        val load = TvLoad(
            command.load,
            address.orEmpty(),
            command.pos.coerceAtLeast(0),
            command.play,
            command.rate,
            command.title,
            playWhatYouCan = command.anyway,
        )
        loaded = load
        if (address == null) {
            Diag.warn(TAG, "dewidebug load ${command.load} is not one of ${line.inLogs}'s own streams; not opened")
            player.stop()
            refused = TvFailure(TvFailure.Kind.NOT_FROM_THE_PHONE)
        } else {
            refused = null
            player.load(load)
        }
    }

    private fun beat() {
        if (clock() - heardAtMs >= timings.lostAfterMs) finish(TvOver.LOST) else report()
    }

    private fun report() {
        if (!greeted) return
        val now = player.now()
        val failure = refused ?: now.failure
        val load = if (refused == null) now.load else loaded?.load ?: 0L
        val answer = line.call(
            "state",
            "load" to load.toString(),
            "pos" to now.positionMs.toString(),
            "playing" to flag(now.playing && failure == null),
            "buffering" to flag(now.buffering && failure == null),
            "ended" to flag(now.ended && failure == null),
            "error" to failure?.onTheWire().orEmpty(),
            "vol" to now.volumePercent?.toString().orEmpty(),
            "cannot" to CannotPlay.onTheWire(now.cannot.takeIf { refused == null }.orEmpty()),
        )
        if (answer?.status != Http.OK) return
        heardAtMs = clock()
        runCatching { TvWire.json.decodeFromString<TvStateAnswer>(answer.body) }.onSuccess {
            phoneNow = it.now
            coming = it.coming
        }
        onChange()
    }

    private fun pauseBeforeTrying() = Thread.sleep(timings.retryMs)

    private companion object {
        const val TAG = "tv-receiver"
        const val PERCENT = 100
    }
}
