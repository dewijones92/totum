package com.dewijones92.totum.cli.serve.cast

import com.dewijones92.totum.playback.cast.contract.CastBench
import com.dewijones92.totum.playback.cast.contract.CastControlContract
import com.dewijones92.totum.playback.cast.control.CastControl
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.io.File
import java.nio.file.Files

class ChromecastContractTest : CastControlContract() {
    override val covers: Class<out CastControl> = PyCastControl::class.java
    override fun newBench(): CastBench = ChromecastBench()
}

private class ChromecastBench : CastBench {
    private val dir: File = Files.createTempDirectory("chromecast").toFile()
    private val script = File(dir, "helper.sh").apply { writeText(HELPER) }
    private var heard = 0
    private var item: String? = null
    private var refuses = false

    override val control: CastControl = PyCastControl(dir.path, "TV", python = "/bin/sh", helper = script.path)
    override var placeMs = 0L
    override var playing = false
    override var volume = 50
    override val saidToBeAFilm: Boolean? get() = null

    override fun look() {
        hearCommands()
        if (item != null) say(if (playing) "PLAYING" else "PAUSED", idle = null)
    }

    override fun playsAt(positionMs: Long) {
        placeMs = positionMs
    }

    override fun pausedByItsOwnRemote() {
        playing = false
    }

    override fun finishes() = isOver("FINISHED")

    override fun refusesWhatComes() {
        refuses = true
    }

    override fun goesAway() {
        File(dir, AWAY).createNewFile()
        playing = false
        item = null
        say("""{"event":"connection","state":"LOST"}""")
    }

    override fun comesBack() {
        File(dir, AWAY).delete()
    }

    override fun close() = say("""{"event":"connection","state":"LOST"}""")

    private fun hearCommands() {
        val written = File(dir, "heard").takeIf { it.exists() }?.readText().orEmpty()
        val lines = written.substringBeforeLast('\n', "").lines().filter { it.isNotBlank() }
        lines.drop(heard).forEach { obey(Json.parseToJsonElement(it).jsonObject) }
        heard = lines.size
    }

    private fun obey(command: JsonObject) {
        when (command.getValue("cmd").jsonPrimitive.content) {
            "load" -> {
                item = command.getValue("url").jsonPrimitive.content
                placeMs = command.getValue("startMs").jsonPrimitive.long
                playing = true
                if (refuses) isOver("ERROR")
            }
            "pause" -> playing = false
            "resume" -> playing = true
            "seek" -> placeMs = command.getValue("positionMs").jsonPrimitive.long
            "volume" -> {
                volume = command.getValue("percent").jsonPrimitive.long.toInt()
                say("""{"event":"volume","percent":$volume}""")
            }
            "stop", "release" -> {
                playing = false
                item = null
            }
        }
    }

    private fun isOver(why: String) {
        say("IDLE", idle = why)
        playing = false
        item = null
    }

    private fun say(state: String, idle: String?) {
        val because = idle?.let { "\"$it\"" }
        say(
            """{"event":"status","state":"$state","idle":$because,"positionMs":$placeMs,""" +
                """"durationMs":600000,"contentId":"$item"}""",
        )
    }

    private fun say(line: String) {
        val run = File(dir, "runs").takeIf { it.exists() }?.readText()?.trim() ?: return
        File(dir, "says.$run").appendText("$line\n")
    }

    private companion object {
        const val AWAY = "away"
        val HELPER = """
            cd "${'$'}1" || exit 1
            if [ -e $AWAY ]; then
              echo '{"event":"error","message":"no Chromecast answered"}'
              exit 2
            fi
            run=${'$'}((${'$'}(cat runs 2>/dev/null || echo 0) + 1))
            : > "says.${'$'}run"
            echo "${'$'}run" > runs
            tail -n +1 -f --pid=${'$'}${'$'} "says.${'$'}run" &
            echo '{"event":"ready","name":"TV","model":"Chromecast"}'
            while read -r line; do printf '%s\n' "${'$'}line" >> heard; done
        """.trimIndent()
    }
}
