package com.dewijones92.totum.queue

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.queue.PlayPlacement
import com.dewijones92.totum.data.radio.RadioVariety
import com.dewijones92.totum.settings.AppPreferences
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

class PlacementChooser(private val prefs: AppPreferences) {
    @Suppress("LongParameterList")
    class Ask internal constructor(
        val entryPoint: String,
        val title: String,
        val count: Int?,
        val shuffles: Boolean,
        val offersShorts: Boolean,
        val remembered: PlayPlacement,
        internal val go: (placement: PlayPlacement, randomStarts: Boolean, includeShorts: Boolean) -> Unit,
        internal val withdrawn: () -> Unit = {},
        val offersVariety: Boolean = false,
    )

    private val asking = MutableSharedFlow<Ask>(extraBufferCapacity = ASKS_HELD)
    val asks: SharedFlow<Ask> = asking.asSharedFlow()

    @Volatile
    private var open: Ask? = null

    val remembered: PlayPlacement get() = prefs.settings.value.playPlacement

    val rememberedVariety: RadioVariety get() = prefs.settings.value.radioVariety

    val rememberedIncludeShorts: Boolean get() = prefs.settings.value.shuffleIncludeShorts

    val rememberedRandomStarts: Boolean get() = prefs.settings.value.shuffleRandomStarts

    fun ask(entryPoint: String, title: String, count: Int? = null, go: (PlayPlacement) -> Unit) =
        offer(Ask(entryPoint, title, count, false, false, remembered, { placement, _, _ -> go(placement) }))

    fun askToShuffle(
        entryPoint: String,
        title: String,
        count: Int? = null,
        go: (placement: PlayPlacement, randomStarts: Boolean) -> Unit,
    ) = offer(
        Ask(entryPoint, title, count, true, false, remembered, go = { placement, random, _ -> go(placement, random) }),
    )

    fun askToShuffleWithShorts(
        entryPoint: String,
        title: String,
        count: Int? = null,
        go: (placement: PlayPlacement, randomStarts: Boolean, includeShorts: Boolean) -> Unit,
    ) = offer(Ask(entryPoint, title, count, true, true, remembered, go))

    suspend fun pick(
        entryPoint: String,
        title: String,
        count: Int? = null,
        offersVariety: Boolean = false,
    ): PlayPlacement? =
        suspendCancellableCoroutine { waiting ->
            offer(
                Ask(
                    entryPoint,
                    title,
                    count,
                    shuffles = false,
                    offersShorts = false,
                    remembered = remembered,
                    go = { placement, _, _ -> waiting.answer(entryPoint, title, placement) },
                    withdrawn = { waiting.answer(entryPoint, title, null) },
                    offersVariety = offersVariety,
                ),
            )
        }

    fun choose(
        ask: Ask,
        placement: PlayPlacement,
        randomStarts: Boolean = false,
        includeShorts: Boolean = false,
        variety: RadioVariety = rememberedVariety,
    ) {
        if (open === ask) open = null
        val changed = placement != ask.remembered
        val shortsBefore = rememberedIncludeShorts
        val randomBefore = rememberedRandomStarts
        val varietyBefore = rememberedVariety
        prefs.setPlayPlacement(placement)
        if (ask.offersVariety && variety != varietyBefore) prefs.setRadioVariety(variety)
        if (ask.offersShorts) prefs.setShuffleIncludeShorts(includeShorts)
        if (ask.shuffles) prefs.setShuffleRandomStarts(randomStarts)
        Diag.log(
            TAG,
            "dewidebug placement: ${ask.entryPoint} \"${ask.title}\" ${countOf(ask.count)} -> ${placement.diagName} " +
                "[remembered=${ask.remembered.diagName} changed=$changed shuffles=${ask.shuffles} " +
                "randomStarts=$randomStarts offersShorts=${ask.offersShorts} includeShorts=$includeShorts " +
                "shortsWasRemembered=$shortsBefore shortsNowRemembered=$rememberedIncludeShorts " +
                "randomWasRemembered=$randomBefore randomNowRemembered=$rememberedRandomStarts " +
                "offersVariety=${ask.offersVariety} varietyWas=${varietyBefore.diagName} " +
                "varietyNow=${rememberedVariety.diagName}]",
        )
        ask.go(placement, randomStarts, includeShorts)
    }

    fun dismissed(ask: Ask) {
        if (open === ask) open = null
        Diag.log(TAG, "dewidebug placement: ${ask.entryPoint} \"${ask.title}\" was cancelled; nothing played or queued")
        ask.withdrawn()
    }

    private fun CancellableContinuation<PlayPlacement?>.answer(
        entryPoint: String,
        title: String,
        placement: PlayPlacement?,
    ) {
        if (isActive) {
            resume(placement)
        } else {
            Diag.log(TAG, "dewidebug placement: $entryPoint \"$title\" was answered after its caller gave up; ignored")
        }
    }

    private fun offer(ask: Ask) {
        if (asking.subscriptionCount.value == 0) {
            Diag.warn(
                TAG,
                "dewidebug placement: ${ask.entryPoint} \"${ask.title}\" found no chooser on screen, so it goes " +
                    "${ask.remembered.diagName} as last chosen rather than doing nothing",
            )
            return ask.go(ask.remembered, false, false)
        }
        open?.let { replaced ->
            Diag.log(
                TAG,
                "dewidebug placement: ${replaced.entryPoint} \"${replaced.title}\" was replaced on screen by " +
                    "${ask.entryPoint} \"${ask.title}\"; nothing played or queued for it",
            )
            replaced.withdrawn()
        }
        open = ask
        Diag.log(
            TAG,
            "dewidebug placement: ${ask.entryPoint} \"${ask.title}\" ${countOf(ask.count)} asking " +
                "[remembered=${ask.remembered.diagName} shuffles=${ask.shuffles} offersShorts=${ask.offersShorts}]",
        )
        asking.tryEmit(ask)
    }

    private fun countOf(count: Int?) = count?.let { "x$it" } ?: "(count not known yet)"

    private companion object {
        const val TAG = "queue"
        const val ASKS_HELD = 4
    }
}
