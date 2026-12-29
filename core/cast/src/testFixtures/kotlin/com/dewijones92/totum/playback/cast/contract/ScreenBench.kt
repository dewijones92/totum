package com.dewijones92.totum.playback.cast.contract

import com.dewijones92.totum.playback.cast.HttpReply
import com.dewijones92.totum.playback.cast.HttpRequest
import com.dewijones92.totum.playback.cast.ScreenCaller
import com.dewijones92.totum.playback.cast.ScreenLink
import com.dewijones92.totum.playback.cast.control.CastControl
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlin.math.roundToInt

public class ScreenBench(
    private val link: ScreenLink,
    override val control: CastControl,
    private val sweep: () -> Unit,
    private val refusal: String = "format",
    private val silenceMs: Long = LONG_SILENCE_MS,
    private val passes: (ms: Long) -> Unit,
) : CastBench {
    private var heardUpTo = 0L
    private var load = 0L
    private var over = false
    private var wrong = false
    private var away = false
    private var refuses = false

    override var placeMs: Long = 0L
        private set
    override var playing: Boolean = false
        private set
    override var volume: Int = 50
        private set
    override val saidToBeAFilm: Boolean? get() = null

    init {
        hello()
    }

    override fun look() {
        if (!away) {
            passes(A_LOOK_MS)
            hearCommands()
            report()
        }
        sweep()
    }

    override fun playsAt(positionMs: Long) {
        placeMs = positionMs
    }

    override fun pausedByItsOwnRemote() {
        playing = false
    }

    override fun finishes() {
        playing = false
        over = true
    }

    override fun refusesWhatComes() {
        refuses = true
    }

    override fun goesAway() {
        away = true
        playing = false
        passes(silenceMs)
    }

    override fun comesBack() {
        away = false
        hello()
    }

    override fun close(): Unit = Unit

    private fun hello() = ask("hello", "name=Silk&codecs=AVC:1080")

    private fun hearCommands() {
        Json.parseToJsonElement(ask("poll", "after=$heardUpTo")).jsonArray.map { it.jsonObject }.forEach { said ->
            heardUpTo = said.getValue("n").jsonPrimitive.long
            obey(said.getValue("command").jsonObject)
        }
    }

    private fun obey(command: JsonObject) {
        when (command.getValue("do").jsonPrimitive.content) {
            "load" -> {
                load = command.getValue("load").jsonPrimitive.long
                placeMs = command.getValue("pos").jsonPrimitive.long
                over = false
                wrong = refuses
                playing = !refuses
            }
            "play" -> playing = true
            "pause", "stop" -> playing = false
            "seek" -> placeMs = command.getValue("pos").jsonPrimitive.long
            "volume" -> volume = (command.getValue("level").jsonPrimitive.double * PERCENT).roundToInt()
        }
    }

    private fun report() = ask(
        "state",
        "load=$load&pos=$placeMs&playing=${flag(playing)}&ended=${flag(over)}&buffering=0&vol=$volume" +
            if (wrong) "&error=$refusal" else "",
    )

    private fun flag(on: Boolean) = if (on) 1 else 0

    private fun ask(what: String, more: String): String {
        val caller = mapOf(ScreenCaller.HEADER.lowercase() to "1")
        val request = HttpRequest("GET", "/screen/$what?id=$ID&$more", caller, "192.168.0.40")
        return String((link.replyTo(request) as HttpReply.Bytes).body)
    }

    public companion object {
        public const val ID: String = "fire1"
        private const val A_LOOK_MS = 1_000L
        private const val LONG_SILENCE_MS = 31_000L
        private const val PERCENT = 100
    }
}
