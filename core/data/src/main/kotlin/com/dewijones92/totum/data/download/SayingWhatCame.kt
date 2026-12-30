package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.WhatCame
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/**
 * Says once per file which one a download really fetches, by which route, and why the routes before it were passed over
 * (ADR 345). It is the one place that says so, for every route.
 */
internal fun Flow<DownloadState>.sayingWhatCame(id: MediaItemId, audioOnly: Boolean): Flow<DownloadState> = flow {
    var said: WhatCame? = null
    collect { state ->
        val came = (state as? DownloadState.Downloading)?.came
        if (came != null && came != said) {
            said = came
            Diag.log("download", "dewidebug ${id.value} ${came.inWords(audioOnly)}")
        }
        emit(state)
    }
}

private fun WhatCame.inWords(audioOnly: Boolean): String =
    "fetches ${format.inWords()}, by ${route.words} [asked for ${if (audioOnly) "its sound" else "the video"}; " +
        "offered ${offered?.inWords() ?: "not known"}; " +
        "passed over: ${passedOver.joinToString("; then ").ifEmpty { "nothing, this was the first choice" }}]"
