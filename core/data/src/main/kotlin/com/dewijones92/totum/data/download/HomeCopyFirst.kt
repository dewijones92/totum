package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Carries
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.FetchedFormat
import com.dewijones92.totum.domain.DownloadFailureCause
import com.dewijones92.totum.domain.DownloadRoute
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.HomeCopy
import com.dewijones92.totum.domain.NO_SMALLER_COPY
import com.dewijones92.totum.domain.ONLY_ITS_SOUND
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.WhatCame
import com.dewijones92.totum.domain.cause
import com.dewijones92.totum.domain.comesInOneSize
import com.dewijones92.totum.domain.hadNoSoundOfItsOwn
import com.dewijones92.totum.domain.pictureStoppedAt
import com.dewijones92.totum.domain.playedFromHome
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import java.io.File

public data class LargerThanAsked(val item: PlayableItem, val heldHeight: Int, val askedHeight: Int)

public class HomeCopyFirst(
    private val atHome: (PlayableItem) -> HomeCopy?,
    private val http: DownloadStrategy,
    private val next: DownloadStrategy,
    private val tellLarger: (LargerThanAsked) -> Unit = {},
    private val deviceBestHeight: () -> Int? = { null },
) : DownloadStrategy {

    override fun download(item: PlayableItem, target: File, audioOnly: Boolean): Flow<DownloadState> =
        download(item, target, audioOnly, maxHeight = null)

    override fun download(item: PlayableItem, target: File, audioOnly: Boolean, maxHeight: Int?): Flow<DownloadState> =
        flow {
            val home = atHome(item)?.takeIf { audioOnly || !it.audioOnly }
            val reach = deviceBestHeight().takeUnless { item.comesInOneSize }
            val effectiveCap = listOfNotNull(maxHeight, reach).minOrNull()
            val asked = effectiveCap?.takeUnless { audioOnly }?.let { AskedHeight(it, heightIsFirm()) }
            val pick = pickOf(home, asked, item.comesInOneSize)
            if (home != null) {
                val sizes = "asked=${asked ?: "best"} deviceBest=${reach ?: "uncapped"}"
                val held = home.inWords(item, audioOnly)
                Diag.log("download", "dewidebug \"${item.item.title}\": $pick [$sizes $held]")
            }
            when {
                pick == Pick.NO_SMALLER -> emit(DownloadState.Failed("$NO_SMALLER_COPY: it comes in one size"))
                home == null || pick == Pick.ELSEWHERE -> emitAll(next.download(item, target, audioOnly, maxHeight))
                pick == Pick.HOME && audioOnly -> homeUnlessItIsAFilm(item, home, target)
                pick == Pick.HOME -> emitAll(fromHome(item, home, target, audioOnly = false, asked))
                else -> elsewhereOrHome(item, home, target, asked)
            }
        }

    private fun HomeCopy.inWords(item: PlayableItem, audioOnly: Boolean): String =
        "atHome=${height?.let { "${it}p" } ?: "height not known"} oneSize=${item.comesInOneSize} " +
            "audioOnly=$audioOnly $url"

    /** What the app fetches by itself is not a whole film from home either: its sound is looked for elsewhere. */
    private suspend fun FlowCollector<DownloadState>.homeUnlessItIsAFilm(
        item: PlayableItem,
        home: HomeCopy,
        target: File,
    ) {
        var tooBig: DownloadState.Failed? = null
        fromHome(item, home, target, audioOnly = true, asked = null)
            .braked(item, target, audioOnly = true, drop = File::scrubPlainFetch)
            .collect { state ->
                val stopped = (state as? DownloadState.Failed)?.takeIf { it.hadNoSoundOfItsOwn }
                if (stopped == null) emit(state) else tooBig = stopped
            }
        if (tooBig != null) emitAll(next.download(item, target, audioOnly = true, maxHeight = null))
    }

    private suspend fun FlowCollector<DownloadState>.elsewhereOrHome(
        item: PlayableItem,
        home: HomeCopy,
        target: File,
        asked: AskedHeight?,
    ) {
        if (target.partIsFromHomeFor(asked)) {
            Diag.log(
                "download",
                "dewidebug \"${item.item.title}\": going on with the copy at home, " +
                    "${target.partialDownload().length()}B of it are here; no copy at " +
                    "${asked ?: "best"} was to be had when it began",
            )
            return emitAll(homeInstead(item, home, target, asked))
        }
        var refusal: DownloadState.Failed? = null
        next.download(item, target, audioOnly = false, maxHeight = asked?.most).collect { got ->
            val state = got.asTheVideoAskedFor()
            if (state is DownloadState.Failed && state.cause in NOT_TO_BE_HAD_THERE) refusal = state else emit(state)
        }
        val refused = refusal ?: return
        if (asked?.firm == true) {
            val gone = refused.cause == DownloadFailureCause.PERMANENT && refused.reason != ONLY_ITS_SOUND &&
                refused.pictureStoppedAt == null
            return emit(if (gone) DownloadState.Failed("$NO_SMALLER_COPY: ${refused.reason}") else refused)
        }
        Diag.warn(
            "download",
            "dewidebug \"${item.item.title}\": no copy at ${asked ?: "best"} to be had (${refused.reason}); " +
                "taking the one at home",
        )
        target.delete()
        target.dropPartialDownload()
        target.engineWorkDir().deleteRecursively()
        emitAll(homeInstead(item, home, target, asked))
    }

    private fun homeInstead(
        item: PlayableItem,
        home: HomeCopy,
        target: File,
        asked: AskedHeight?,
    ): Flow<DownloadState> {
        var noted = false
        return fromHome(item, home, target, audioOnly = false, asked).onEach { state ->
            if (!noted && state is DownloadState.Downloading) {
                noted = true
                target.notePartIsFromHome(asked)
            }
            if (state is DownloadState.Downloaded) target.dropPartialDownload()
        }
    }

    private fun fromHome(
        item: PlayableItem,
        home: HomeCopy,
        target: File,
        audioOnly: Boolean,
        asked: AskedHeight?,
    ): Flow<DownloadState> = http.download(item.playedFromHome(home), target, audioOnly).map { state ->
        if (state is DownloadState.Downloading) return@map state.copy(came = home.asWhatCame())
        if (state !is DownloadState.Downloaded) return@map state
        val held = home.height
        if (held != null && asked != null && held > asked.most) tellLarger(LargerThanAsked(item, held, asked.most))
        state.copy(audioOnly = home.audioOnly)
    }

    private fun HomeCopy.asWhatCame() = WhatCame(
        DownloadRoute.FROM_HOME,
        FetchedFormat(if (audioOnly) Carries.SOUND else Carries.FILM, height = height),
    )

    private enum class Pick(val words: String) {
        HOME("copying the finished copy from home"),
        ELSEWHERE("nothing at home to copy, so it is fetched"),
        ELSEWHERE_FIRST("the copy at home does not fit the height asked for, so it is fetched"),
        NO_SMALLER("the copy at home is the only size there is"),
        ;

        override fun toString(): String = words
    }

    private companion object {
        val NOT_TO_BE_HAD_THERE = setOf(
            DownloadFailureCause.PERMANENT,
            DownloadFailureCause.REFUSED,
            DownloadFailureCause.TOLD_TO_WAIT,
        )

        fun pickOf(home: HomeCopy?, asked: AskedHeight?, oneSize: Boolean): Pick {
            if (home == null) return Pick.ELSEWHERE
            if (asked == null) return Pick.HOME
            val fits = home.height?.let { it <= asked.most } ?: !asked.firm
            return when {
                fits -> Pick.HOME
                !oneSize -> Pick.ELSEWHERE_FIRST
                asked.firm -> Pick.NO_SMALLER
                else -> Pick.HOME
            }
        }
    }
}
