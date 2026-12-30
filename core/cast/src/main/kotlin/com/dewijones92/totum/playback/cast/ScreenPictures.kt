package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import java.util.concurrent.ConcurrentHashMap

internal class ScreenPictures(private val now: () -> Long) {

    private class Held(now: () -> Long, id: String) {
        val judge = ScreenPictureJudge(now) { Diag.log(TAG, "screen $id $it") }
        var toldAtMs = Long.MIN_VALUE
        var stuck = false
        var waited = 0
    }

    private val screens = ConcurrentHashMap<String, Held>()

    fun heard(id: String, query: Map<String, String>): String? {
        val flow = ScreenFlow.of(query) ?: return null
        val held = screens.getOrPut(id) { Held(now, id) }
        log(id, held, flow)
        val step = held.judge.heard(flow) ?: return null
        val sentence = "screen $id: the picture goes ${if (step.up) "up" else "down"} from " +
            "${flow.picture?.rung?.text} to ${step.to.rung.text} because ${step.why} [${flow.inShort}]"
        if (step.up) Diag.log(TAG, sentence) else Diag.warn(TAG, sentence)
        return pictureCommand(step)
    }

    fun forget(ids: Collection<String>) = ids.forEach(screens::remove)

    private fun log(id: String, held: Held, flow: ScreenFlow) = synchronized(held) {
        if (flow.stuck != held.stuck) {
            held.stuck = flow.stuck
            val what = if (flow.stuck) "has media in hand but stands still; it starts itself again" else "moves again"
            Diag.warn(TAG, "screen $id $what (${flow.inShort})")
        }
        if (flow.playing && flow.buffering) held.waited++
        val due = held.toldAtMs == Long.MIN_VALUE || now() - held.toldAtMs >= TELL_EVERY_MS
        if (flow.playing && due) {
            held.toldAtMs = now()
            Diag.log(TAG, "screen $id flow: ${flow.inShort}; ${held.waited} report(s) of waiting since the last line")
            held.waited = 0
        }
    }

    private companion object {
        const val TAG = "screen"
        const val TELL_EVERY_MS = 30_000L
    }
}

internal fun pictureCommand(step: ScreenStep): String =
    """{"do":"quality","height":${step.to.rung.height},"why":"${if (step.up) "better" else "slow"}"}"""

public const val FRESH_SOUND_COMMAND: String = """{"do":"sound"}"""
