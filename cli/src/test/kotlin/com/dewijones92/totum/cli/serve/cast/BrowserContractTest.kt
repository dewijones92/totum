package com.dewijones92.totum.cli.serve.cast

import com.dewijones92.totum.playback.cast.HttpReply
import com.dewijones92.totum.playback.cast.HttpRequest
import com.dewijones92.totum.playback.cast.ScreenCaller
import com.dewijones92.totum.playback.cast.contract.CastBench
import com.dewijones92.totum.playback.cast.contract.CastControlContract
import com.dewijones92.totum.playback.cast.contract.CastPromise
import com.dewijones92.totum.playback.cast.control.CastControl
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlin.math.roundToInt

class BrowserContractTest : CastControlContract() {
    override val covers: Class<out CastControl> = BrowserControl::class.java
    override fun newBench(): CastBench = BrowserBench()
    override val gaps = mapOf(
        CastPromise.A_FAILURE_IS_TOLD to "what the page says went wrong is written to the log and nowhere else",
    )
}

private class BrowserBench : CastBench {
    private var now = 1_000L
    private val screens = BrowserScreens({ "<html data-host=\"phone\"></html>".toByteArray() }, { now }, pollWaitMs = 0)
    private var heardUpTo = 0L
    private var load = 0L
    private var over = false
    private var wrong = false
    private var away = false
    private var refuses = false

    override val control: CastControl = BrowserControl(ID, screens) { now }
    override var placeMs = 0L
    override var playing = false
    override var volume = 50
    override val saidToBeAFilm: Boolean? get() = null

    init {
        hello()
    }

    override fun look() {
        if (!away) {
            now += A_LOOK_MS
            hearCommands()
            report()
        }
        screens.sweep()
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
        now += LONG_SILENCE_MS
    }

    override fun comesBack() {
        away = false
        hello()
    }

    override fun close() = Unit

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
            if (wrong) "&error=format" else "",
    )

    private fun flag(on: Boolean) = if (on) 1 else 0

    private fun ask(what: String, more: String): String {
        val caller = mapOf(ScreenCaller.HEADER.lowercase() to "1")
        val request = HttpRequest("GET", "/screen/$what?id=$ID&$more", caller, "192.168.0.40")
        return String((screens.link.replyTo(request) as HttpReply.Bytes).body)
    }

    private companion object {
        const val ID = "fire1"
        const val A_LOOK_MS = 1_000L
        const val LONG_SILENCE_MS = 31_000L
        const val PERCENT = 100
    }
}
