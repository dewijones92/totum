package com.dewijones92.totum.queue

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.queue.PlayPlacement
import com.dewijones92.totum.settings.AppPreferences
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

class PlacementChooser(private val prefs: AppPreferences) {
    class Ask internal constructor(
        val entryPoint: String,
        val title: String,
        val count: Int?,
        val shuffles: Boolean,
        val remembered: PlayPlacement,
        internal val go: (PlayPlacement, Boolean) -> Unit,
    )

    private val asking = MutableSharedFlow<Ask>(extraBufferCapacity = ASKS_HELD)
    val asks: SharedFlow<Ask> = asking.asSharedFlow()

    val remembered: PlayPlacement get() = prefs.settings.value.playPlacement

    fun ask(entryPoint: String, title: String, count: Int? = null, go: (PlayPlacement) -> Unit) =
        offer(Ask(entryPoint, title, count, shuffles = false, remembered) { placement, _ -> go(placement) })

    fun askToShuffle(
        entryPoint: String,
        title: String,
        count: Int? = null,
        go: (placement: PlayPlacement, randomStarts: Boolean) -> Unit,
    ) = offer(Ask(entryPoint, title, count, shuffles = true, remembered, go))

    fun choose(ask: Ask, placement: PlayPlacement, randomStarts: Boolean = false) {
        val changed = placement != ask.remembered
        prefs.setPlayPlacement(placement)
        Diag.log(
            TAG,
            "dewidebug placement: ${ask.entryPoint} \"${ask.title}\" ${countOf(ask.count)} -> ${placement.diagName} " +
                "[remembered=${ask.remembered.diagName} changed=$changed shuffles=${ask.shuffles} " +
                "randomStarts=$randomStarts]",
        )
        ask.go(placement, randomStarts)
    }

    fun dismissed(ask: Ask) {
        Diag.log(TAG, "dewidebug placement: ${ask.entryPoint} \"${ask.title}\" was cancelled; nothing played or queued")
    }

    private fun offer(ask: Ask) {
        if (asking.subscriptionCount.value == 0) {
            Diag.warn(
                TAG,
                "dewidebug placement: ${ask.entryPoint} \"${ask.title}\" found no chooser on screen, so it goes " +
                    "${ask.remembered.diagName} as last chosen rather than doing nothing",
            )
            return ask.go(ask.remembered, false)
        }
        Diag.log(
            TAG,
            "dewidebug placement: ${ask.entryPoint} \"${ask.title}\" ${countOf(ask.count)} asking " +
                "[remembered=${ask.remembered.diagName} shuffles=${ask.shuffles}]",
        )
        asking.tryEmit(ask)
    }

    private fun countOf(count: Int?) = count?.let { "x$it" } ?: "(count not known yet)"

    private companion object {
        const val TAG = "queue"
        const val ASKS_HELD = 4
    }
}
