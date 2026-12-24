package com.dewijones92.totum.reminders.kit

import com.dewijones92.totum.common.Diag

internal interface SpeechEngine {
    fun utter(text: String, volume: Float, onDone: () -> Unit): Boolean

    fun stop()

    fun shutdown()
}

internal fun interface SpeechEngines {
    fun open(onReady: (ready: Boolean) -> Unit): SpeechEngine
}

internal class AlarmSpeech(private val tag: String, private val engines: SpeechEngines) {
    private var engine: SpeechEngine? = null
    private var ready = false
    private var opening = 0
    private var line: Line? = null

    val speaking: Boolean get() = line != null

    fun speak(text: String, volume: Float, onDone: () -> Unit) {
        val next = Line(text, volume, onDone)
        line = next
        when {
            ready -> engine?.let { utter(it, next) }
            engine == null -> open()
            else -> Diag.log(tag, "dewidebug voice waits for text-to-speech, which is still starting")
        }
    }

    fun stop() {
        line = null
        engine?.stop()
    }

    fun shutdown() {
        stop()
        opening++
        ready = false
        engine?.shutdown()
        if (engine != null) Diag.log(tag, "dewidebug voice text-to-speech shut down")
        engine = null
    }

    private fun open() {
        val mine = ++opening
        var answer: Boolean? = null
        val opened = engines.open { ok ->
            answer = ok
            if (mine == opening && engine != null) answered(ok)
        }
        engine = opened
        answer?.let(::answered)
    }

    private fun answered(ok: Boolean) {
        Diag.log(tag, "dewidebug voice text-to-speech ready=$ok still wanted=$speaking")
        ready = ok
        val waiting = line
        if (!ok) {
            engine?.shutdown()
            engine = null
            waiting?.let(::finished)
            return
        }
        engine?.let { open -> waiting?.let { utter(open, it) } }
    }

    private fun utter(engine: SpeechEngine, next: Line) {
        val started = engine.utter(next.text, next.volume) { finished(next) }
        Diag.log(tag, "dewidebug voice speaking \"${next.text}\" started=$started")
        if (!started) finished(next)
    }

    private fun finished(done: Line) {
        if (line !== done) return
        line = null
        done.onDone()
    }

    private class Line(val text: String, val volume: Float, val onDone: () -> Unit)
}
